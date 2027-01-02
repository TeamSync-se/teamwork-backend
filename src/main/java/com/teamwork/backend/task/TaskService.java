package com.teamwork.backend.task;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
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
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.common.search.SearchQuery;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.task.dto.CreateTaskRequest;
import com.teamwork.backend.task.dto.TaskDetailResponse;
import com.teamwork.backend.task.dto.TaskSummaryResponse;
import com.teamwork.backend.task.dto.TaskUserSummaryResponse;
import com.teamwork.backend.task.dto.UpdateTaskRequest;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Nghiệp vụ xem, tạo, chỉnh sửa, phân công lại và cập nhật trạng thái nhiệm vụ của nhóm (UC10, UC11).
 */
@Service
public class TaskService {

	private static final Sort DEFAULT_LIST_SORT = Sort.by(Sort.Order.asc("dueDate"), Sort.Order.asc("id"));

	private final TaskRepository taskRepository;

	private final GroupAccessService groupAccessService;

	private final UserRepository userRepository;

	private final Clock clock;

	private final ApplicationEventPublisher events;

	public TaskService(TaskRepository taskRepository, GroupAccessService groupAccessService,
			UserRepository userRepository, Clock clock, ApplicationEventPublisher events) {
		this.taskRepository = taskRepository;
		this.groupAccessService = groupAccessService;
		this.userRepository = userRepository;
		this.clock = clock;
		this.events = events;
	}

	/**
	 * Xem danh sách nhiệm vụ của nhóm {@code groupId} với bộ lọc tùy chọn và phân trang; mọi thành viên hiện tại của
	 * nhóm đều được truy cập. Sắp xếp ổn định theo {@code dueDate} tăng dần, sau đó {@code id} tăng dần.
	 */
	@Transactional(readOnly = true)
	public PageResponse<TaskSummaryResponse> listTasks(Long groupId, Long currentUserId, String q, TaskStatus status,
			Long assigneeId, int page, int size) {
		String normalizedQuery = SearchQuery.normalize(q);
		this.groupAccessService.requireMember(groupId, currentUserId);
		Specification<Task> specification = filterTasks(groupId, normalizedQuery, status, assigneeId);
		Pageable pageable = PageRequest.of(page, size, DEFAULT_LIST_SORT);
		if (pageable.getOffset() > Integer.MAX_VALUE) {
			// JPA không nhận vị trí bắt đầu vượt kiểu int; trang chắc chắn rỗng nên chỉ cần đếm tổng số
			long total = this.taskRepository.count(specification);
			return toSummaryPage(new PageImpl<>(List.of(), pageable, total));
		}
		return toSummaryPage(this.taskRepository.findAll(specification, pageable));
	}

	/**
	 * Xem chi tiết một nhiệm vụ {@code taskId} trong nhóm {@code groupId}; mọi thành viên hiện tại của nhóm đều được
	 * truy cập.
	 */
	@Transactional(readOnly = true)
	public TaskDetailResponse getTask(Long groupId, Long taskId, Long currentUserId) {
		this.groupAccessService.requireMember(groupId, currentUserId);
		Task task = this.taskRepository.findByIdAndGroupId(taskId, groupId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhiệm vụ"));
		return toDetailResponse(task);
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
		this.events.publishEvent(TaskNotificationEvent.assigned(saved, currentUserId));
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
		boolean dueDateChanged = !task.getDueDate().equals(nextDueDate);
		Instant now = Instant.now(this.clock);
		task.updateDetails(nextTitle, nextDescription, nextDueDate, now);
		Task saved = this.taskRepository.save(task);
		if (dueDateChanged) {
			this.events.publishEvent(TaskNotificationEvent.updated(saved, currentUserId));
		}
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
			this.events.publishEvent(TaskNotificationEvent.assigned(task, currentUserId));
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
			this.events.publishEvent(TaskNotificationEvent.updated(task, currentUserId));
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

	private static Specification<Task> filterTasks(Long groupId, String normalizedQuery, TaskStatus status,
			Long assigneeId) {
		return (root, query, cb) -> {
			List<Predicate> predicates = new ArrayList<>();
			predicates.add(cb.equal(root.get("groupId"), groupId));
			if (status != null) {
				predicates.add(cb.equal(root.get("status"), status));
			}
			if (assigneeId != null) {
				predicates.add(cb.equal(root.get("assigneeId"), assigneeId));
			}
			if (!normalizedQuery.isEmpty()) {
				String pattern = "%" + escapeLike(normalizedQuery.toLowerCase(Locale.ROOT)) + "%";
				predicates.add(cb.like(cb.lower(root.get("title")), pattern, '\\'));
			}
			return cb.and(predicates.toArray(Predicate[]::new));
		};
	}

	private static String escapeLike(String value) {
		return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	private PageResponse<TaskSummaryResponse> toSummaryPage(Page<Task> taskPage) {
		if (taskPage.isEmpty()) {
			return new PageResponse<>(List.of(), taskPage.getNumber(), taskPage.getSize(),
					taskPage.getTotalElements(), taskPage.getTotalPages());
		}
		Set<Long> userIds = new LinkedHashSet<>();
		for (Task task : taskPage.getContent()) {
			userIds.add(task.getAssigneeId());
			userIds.add(task.getCreatorId());
		}
		Map<Long, User> usersById = this.userRepository.findAllById(userIds)
			.stream()
			.collect(Collectors.toMap(User::getId, Function.identity()));
		return PageResponse.of(taskPage, task -> new TaskSummaryResponse(
				task.getId(),
				task.getTitle(),
				task.getStatus(),
				task.getDueDate(),
				toUserSummary(task.getAssigneeId(), usersById),
				toUserSummary(task.getCreatorId(), usersById),
				task.getCreatedAt()));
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
