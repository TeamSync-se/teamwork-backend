package com.teamwork.backend.task;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.access.GroupMembership;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.error.FieldErrorDetail;
import com.teamwork.backend.common.error.FieldValidationException;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.task.dto.CreateTaskRequest;
import com.teamwork.backend.task.dto.TaskDetailResponse;
import com.teamwork.backend.task.dto.TaskUserSummaryResponse;
import com.teamwork.backend.task.dto.UpdateTaskRequest;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Nghiệp vụ tạo, chỉnh sửa, phân công lại và cập nhật trạng thái nhiệm vụ của nhóm (UC10, UC11).
 */
@Service
public class TaskService {

	private final TaskRepository taskRepository;

	private final GroupAccessService groupAccessService;

	private final UserRepository userRepository;

	private final Clock clock;

	public TaskService(TaskRepository taskRepository, GroupAccessService groupAccessService,
			UserRepository userRepository, Clock clock) {
		this.taskRepository = taskRepository;
		this.groupAccessService = groupAccessService;
		this.userRepository = userRepository;
		this.clock = clock;
	}

	/**
	 * Tạo nhiệm vụ mới trong nhóm {@code groupId}; chỉ trưởng nhóm được phép tạo và người phụ trách phải là thành
	 * viên hiện tại của nhóm.
	 */
	@Transactional
	public TaskDetailResponse createTask(Long groupId, Long currentUserId, CreateTaskRequest request) {
		this.groupAccessService.requireRole(groupId, currentUserId, GroupRole.LEADER);

		List<FieldErrorDetail> errors = new ArrayList<>();
		LocalDate today = LocalDate.now(this.clock);
		if (request.dueDate().isBefore(today)) {
			errors.add(new FieldErrorDetail("dueDate", "Hạn chót không được ở trong quá khứ"));
		}
		if (!isCurrentMember(groupId, request.assigneeId())) {
			errors.add(invalidAssignee());
		}
		if (!errors.isEmpty()) {
			throw new FieldValidationException(errors);
		}

		Instant now = Instant.now(this.clock);
		Task task = new Task(groupId, request.title(), request.description(), request.dueDate(), request.assigneeId(),
				currentUserId, now);
		Task saved = this.taskRepository.save(task);
		return toDetailResponse(saved);
	}

	/**
	 * Cập nhật từng phần {@code title}, {@code description}, {@code dueDate} cho nhiệm vụ {@code taskId} thuộc nhóm
	 * {@code groupId}; giữ đúng thứ tự kiểm tra {@code 404 (nhóm/nhiệm vụ) -> 403 -> 400} theo hợp đồng API.
	 */
	@Transactional
	public TaskDetailResponse updateTask(Long groupId, Long taskId, Long currentUserId, UpdateTaskRequest request) {
		Task task = requireTaskForLeaderUpdate(groupId, taskId, currentUserId);

		if (request.dueDateProvided()) {
			LocalDate today = LocalDate.now(this.clock);
			if (request.dueDate().isBefore(today)) {
				throw new FieldValidationException(
						List.of(new FieldErrorDetail("dueDate", "Hạn chót không được ở trong quá khứ")));
			}
		}

		String nextTitle = request.titleProvided() ? request.title() : task.getTitle();
		String nextDescription = request.descriptionProvided() ? request.description() : task.getDescription();
		LocalDate nextDueDate = request.dueDateProvided() ? request.dueDate() : task.getDueDate();
		Instant now = Instant.now(this.clock);
		task.updateDetails(nextTitle, nextDescription, nextDueDate, now);
		Task saved = this.taskRepository.save(task);
		return toDetailResponse(saved);
	}

	@Transactional
	public TaskDetailResponse reassignTask(Long groupId, Long taskId, Long currentUserId, Long assigneeId) {
		Task task = requireTaskForLeaderUpdate(groupId, taskId, currentUserId);
		if (!isCurrentMember(groupId, assigneeId)) {
			throw new FieldValidationException(List.of(invalidAssignee()));
		}
		if (!task.getAssigneeId().equals(assigneeId)) {
			task.reassignTo(assigneeId, this.clock.instant());
		}
		return toDetailResponse(task);
	}

	/**
	 * Cập nhật trạng thái nhiệm vụ {@code taskId} trong nhóm {@code groupId}; cho phép người phụ trách hiện tại hoặc
	 * trưởng nhóm thực hiện, giữ thứ tự {@code 404 -> 403} và không đổi {@code updatedAt} khi trạng thái không đổi.
	 */
	@Transactional
	public TaskDetailResponse updateTaskStatus(Long groupId, Long taskId, Long currentUserId, TaskStatus status) {
		GroupMembership membership = this.groupAccessService.requireMember(groupId, currentUserId);
		if (!membership.isLeader()) {
			// Kiểm tra tồn tại và quyền phụ trách không khóa dòng trước để giữ thứ tự 404 -> 403 và tránh MEMBER không có quyền chiếm khóa
			Long assigneeId = this.taskRepository.findAssigneeIdByIdAndGroupId(taskId, groupId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhiệm vụ"));
			if (!assigneeId.equals(currentUserId)) {
				throw new BusinessException(CommonErrorCode.FORBIDDEN,
						"Chỉ người phụ trách hoặc Trưởng nhóm được cập nhật trạng thái nhiệm vụ");
			}
		}
		Task task = this.taskRepository.findByIdAndGroupIdForUpdate(taskId, groupId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhiệm vụ"));
		if (!membership.isLeader() && !task.getAssigneeId().equals(currentUserId)) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN,
					"Chỉ người phụ trách hoặc Trưởng nhóm được cập nhật trạng thái nhiệm vụ");
		}
		if (task.getStatus() != status) {
			task.changeStatus(status, this.clock.instant());
		}
		return toDetailResponse(task);
	}

	private boolean isCurrentMember(Long groupId, Long userId) {
		return !this.groupAccessService.filterMemberIds(groupId, List.of(userId)).isEmpty();
	}

	private static FieldErrorDetail invalidAssignee() {
		return new FieldErrorDetail("assigneeId", "Người phụ trách phải là thành viên của nhóm");
	}

	private Task requireTaskForLeaderUpdate(Long groupId, Long taskId, Long currentUserId) {
		GroupMembership membership = this.groupAccessService.requireMember(groupId, currentUserId);
		if (!membership.isLeader()) {
			// Kiểm tra tồn tại không khóa dòng trước khi từ chối quyền để giữ thứ tự 404 -> 403 và tránh MEMBER chiếm khóa
			if (this.taskRepository.findByIdAndGroupId(taskId, groupId).isEmpty()) {
				throw new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhiệm vụ");
			}
			throw new BusinessException(CommonErrorCode.FORBIDDEN, "Chỉ Trưởng nhóm được thực hiện thao tác này");
		}
		return this.taskRepository.findByIdAndGroupIdForUpdate(taskId, groupId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhiệm vụ"));
	}

	private TaskDetailResponse toDetailResponse(Task task) {
		// Set.of(a, b) ném IllegalArgumentException nếu a == b (trường hợp trưởng nhóm tự giao cho chính mình)
		Set<Long> userIds = task.getAssigneeId().equals(task.getCreatorId())
				? Set.of(task.getAssigneeId())
				: Set.of(task.getAssigneeId(), task.getCreatorId());
		Map<Long, User> usersById = this.userRepository.findAllById(userIds)
			.stream()
			.collect(Collectors.toMap(User::getId, Function.identity()));
		return new TaskDetailResponse(
				task.getId(),
				task.getGroupId(),
				task.getTitle(),
				task.getDescription(),
				task.getStatus(),
				task.getDueDate(),
				toUserSummary(task.getAssigneeId(), usersById),
				toUserSummary(task.getCreatorId(), usersById),
				task.getCreatedAt(),
				task.getUpdatedAt());
	}

	private static TaskUserSummaryResponse toUserSummary(Long userId, Map<Long, User> usersById) {
		User user = usersById.get(userId);
		if (user == null) {
			throw new IllegalStateException("Không tìm thấy thông tin người dùng id=" + userId);
		}
		return new TaskUserSummaryResponse(user.getId(), user.getFullName());
	}

}
