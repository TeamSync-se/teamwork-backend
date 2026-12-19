package com.teamwork.backend.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.access.GroupMembership;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.error.FieldErrorDetail;
import com.teamwork.backend.common.error.FieldValidationException;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.task.dto.CreateTaskRequest;
import com.teamwork.backend.task.dto.TaskDetailResponse;
import com.teamwork.backend.task.dto.TaskSummaryResponse;
import com.teamwork.backend.task.dto.UpdateTaskRequest;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Unit test cho {@link TaskService} với {@link Clock} cố định ở múi giờ Việt Nam và các kịch bản biên (#20).
 */
@ExtendWith(MockitoExtension.class)
class TaskServiceTests {

	private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

	/** 00:30 giờ Việt Nam ngày 2026-11-30, tương ứng 17:30 UTC ngày 2026-11-29 (lệch ngày so với UTC). */
	private static final Instant VN_AFTER_MIDNIGHT_INSTANT = Instant.parse("2026-11-29T17:30:00Z");

	private static final long GROUP_ID = 3L;

	private static final long LEADER_ID = 1L;

	private static final long ASSIGNEE_ID = 2L;

	private static final long TASK_ID = 12L;

	@Mock
	private TaskRepository taskRepository;

	@Mock
	private GroupAccessService groupAccessService;

	@Mock
	private UserRepository userRepository;

	@Mock
	private ApplicationEventPublisher events;

	private User leader;

	private User assignee;

	@BeforeEach
	void setUpUsers() {
		this.leader = new User("Nguyễn Minh Tuấn", "leader@example.com", "$2a$10$hash1");
		ReflectionTestUtils.setField(this.leader, "id", LEADER_ID);
		this.assignee = new User("Phạm Đức An", "member@example.com", "$2a$10$hash2");
		ReflectionTestUtils.setField(this.assignee, "id", ASSIGNEE_ID);
	}

	@Test
	void createTaskUsesVietnamDateAfterMidnightUtcOffset() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		TaskService service = new TaskService(this.taskRepository, this.groupAccessService, this.userRepository,
				fixedClock, this.events);

		given(this.groupAccessService.requireRole(GROUP_ID, LEADER_ID, GroupRole.LEADER))
			.willReturn(new GroupMembership(GROUP_ID, LEADER_ID, GroupRole.LEADER));
		given(this.groupAccessService.filterMemberIds(GROUP_ID, List.of(ASSIGNEE_ID))).willReturn(Set.of(ASSIGNEE_ID));
		given(this.taskRepository.save(any(Task.class))).willAnswer(invocation -> {
			Task task = invocation.getArgument(0);
			ReflectionTestUtils.setField(task, "id", TASK_ID);
			return task;
		});
		given(this.userRepository.findAllById(Set.of(ASSIGNEE_ID, LEADER_ID)))
			.willReturn(List.of(this.leader, this.assignee));

		// Theo UTC vẫn đang là 2026-11-29, nhưng theo giờ Việt Nam đã sang 2026-11-30 nên 2026-11-29 là quá khứ
		CreateTaskRequest utcYesterdayRequest = new CreateTaskRequest("Nhiệm vụ quá hạn VN", null,
				LocalDate.of(2026, 11, 29), ASSIGNEE_ID);
		assertThatThrownBy(() -> service.createTask(GROUP_ID, LEADER_ID, utcYesterdayRequest))
			.isInstanceOf(FieldValidationException.class)
			.satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors())
				.containsExactly(new FieldErrorDetail("dueDate", "Hạn chót không được ở trong quá khứ")));

		// Ngày 2026-11-30 theo giờ Việt Nam là hôm nay -> hợp lệ
		CreateTaskRequest vnTodayRequest = new CreateTaskRequest("Nhiệm vụ đúng hạn VN", null,
				LocalDate.of(2026, 11, 30), ASSIGNEE_ID);
		TaskDetailResponse response = service.createTask(GROUP_ID, LEADER_ID, vnTodayRequest);

		assertThat(response.id()).isEqualTo(TASK_ID);
		assertThat(response.dueDate()).isEqualTo(LocalDate.of(2026, 11, 30));
		assertThat(response.createdAt()).isEqualTo(VN_AFTER_MIDNIGHT_INSTANT);
		assertThat(response.updatedAt()).isEqualTo(VN_AFTER_MIDNIGHT_INSTANT);
		verify(this.userRepository).findAllById(Set.of(ASSIGNEE_ID, LEADER_ID));
	}

	@Test
	void updateTaskSucceedsWhenPastDueDateOmittedAndOldAssigneeLeftGroupAndRefreshesUpdatedAt() {
		Instant createdAt = Instant.parse("2026-11-20T08:00:00Z");
		Instant patchAt = Instant.parse("2026-11-30T09:15:45.789Z");
		Clock fixedClock = Clock.fixed(patchAt, VIETNAM_ZONE);
		TaskService service = new TaskService(this.taskRepository, this.groupAccessService, this.userRepository,
				fixedClock, this.events);

		Task existing = new Task(GROUP_ID, "Tiêu đề cũ", "Mô tả cũ", LocalDate.of(2026, 11, 25), ASSIGNEE_ID, LEADER_ID,
				createdAt);
		ReflectionTestUtils.setField(existing, "id", TASK_ID);

		given(this.groupAccessService.requireMember(GROUP_ID, LEADER_ID))
			.willReturn(new GroupMembership(GROUP_ID, LEADER_ID, GroupRole.LEADER));
		given(this.taskRepository.findByIdAndGroupIdForUpdate(TASK_ID, GROUP_ID)).willReturn(Optional.of(existing));
		given(this.taskRepository.save(any(Task.class))).willAnswer(invocation -> invocation.getArgument(0));
		// Old assignee đã rời nhóm (không còn trong group_members) nhưng vẫn còn trong users
		given(this.userRepository.findAllById(Set.of(ASSIGNEE_ID, LEADER_ID)))
			.willReturn(List.of(this.leader, this.assignee));

		UpdateTaskRequest patchTitleAndClearDescription = new UpdateTaskRequest(true, "Tiêu đề mới", true, null, false,
				null);
		TaskDetailResponse response = service.updateTask(GROUP_ID, TASK_ID, LEADER_ID, patchTitleAndClearDescription);

		assertThat(response.title()).isEqualTo("Tiêu đề mới");
		assertThat(response.description()).isNull();
		assertThat(response.dueDate()).isEqualTo(LocalDate.of(2026, 11, 25));
		assertThat(response.assignee().id()).isEqualTo(ASSIGNEE_ID);
		assertThat(response.createdAt()).isEqualTo(createdAt);
		assertThat(response.updatedAt()).isEqualTo(patchAt);
		verify(this.taskRepository, never()).findByIdAndGroupId(any(), any());
	}

	@Test
	void updateTaskAsMemberChecksExistenceWithoutRowLockAndPreserves404Before403() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		TaskService service = new TaskService(this.taskRepository, this.groupAccessService, this.userRepository,
				fixedClock, this.events);
		UpdateTaskRequest patchRequest = new UpdateTaskRequest(true, "Tiêu đề thử", false, null, false, null);

		given(this.groupAccessService.requireMember(GROUP_ID, ASSIGNEE_ID))
			.willReturn(new GroupMembership(GROUP_ID, ASSIGNEE_ID, GroupRole.MEMBER));
		given(this.taskRepository.findByIdAndGroupId(TASK_ID, GROUP_ID)).willReturn(Optional.empty());

		assertThatThrownBy(() -> service.updateTask(GROUP_ID, TASK_ID, ASSIGNEE_ID, patchRequest))
			.isInstanceOf(BusinessException.class)
			.satisfies(ex -> {
				BusinessException businessException = (BusinessException) ex;
				assertThat(businessException.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND);
				assertThat(businessException.getMessage()).isEqualTo("Không tìm thấy nhiệm vụ");
			});

		Task existing = new Task(GROUP_ID, "Tiêu đề cũ", "Mô tả cũ", LocalDate.of(2026, 11, 30), ASSIGNEE_ID, LEADER_ID,
				VN_AFTER_MIDNIGHT_INSTANT);
		ReflectionTestUtils.setField(existing, "id", TASK_ID);
		given(this.taskRepository.findByIdAndGroupId(TASK_ID, GROUP_ID)).willReturn(Optional.of(existing));

		assertThatThrownBy(() -> service.updateTask(GROUP_ID, TASK_ID, ASSIGNEE_ID, patchRequest))
			.isInstanceOf(BusinessException.class)
			.satisfies(ex -> {
				BusinessException businessException = (BusinessException) ex;
				assertThat(businessException.getErrorCode()).isEqualTo(CommonErrorCode.FORBIDDEN);
				assertThat(businessException.getMessage()).isEqualTo("Chỉ Trưởng nhóm được thực hiện thao tác này");
			});

		verify(this.taskRepository, never()).findByIdAndGroupIdForUpdate(any(), any());
	}

	@Test
	void createTaskSelfAssignQueriesSingleUserIdWithoutDuplicateSetError() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		TaskService service = new TaskService(this.taskRepository, this.groupAccessService, this.userRepository,
				fixedClock, this.events);

		given(this.groupAccessService.requireRole(GROUP_ID, LEADER_ID, GroupRole.LEADER))
			.willReturn(new GroupMembership(GROUP_ID, LEADER_ID, GroupRole.LEADER));
		given(this.groupAccessService.filterMemberIds(GROUP_ID, List.of(LEADER_ID))).willReturn(Set.of(LEADER_ID));
		given(this.taskRepository.save(any(Task.class))).willAnswer(invocation -> {
			Task task = invocation.getArgument(0);
			ReflectionTestUtils.setField(task, "id", TASK_ID);
			return task;
		});
		given(this.userRepository.findAllById(Set.of(LEADER_ID))).willReturn(List.of(this.leader));

		CreateTaskRequest selfAssignRequest = new CreateTaskRequest("Tự phụ trách", null, LocalDate.of(2026, 11, 30),
				LEADER_ID);
		TaskDetailResponse response = service.createTask(GROUP_ID, LEADER_ID, selfAssignRequest);

		assertThat(response.assignee().id()).isEqualTo(LEADER_ID);
		assertThat(response.creator().id()).isEqualTo(LEADER_ID);
		verify(this.userRepository).findAllById(Set.of(LEADER_ID));
	}

	@Test
	@SuppressWarnings("unchecked")
	void listTasksBatchLoadsUsersOnceAndSkipsUserQueryWhenPageIsEmpty() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		TaskService service = new TaskService(this.taskRepository, this.groupAccessService, this.userRepository,
				fixedClock, this.events);

		Task first = new Task(GROUP_ID, "Nhiệm vụ 1", null, LocalDate.of(2026, 12, 1), ASSIGNEE_ID, LEADER_ID,
				VN_AFTER_MIDNIGHT_INSTANT);
		ReflectionTestUtils.setField(first, "id", 10L);
		Task second = new Task(GROUP_ID, "Nhiệm vụ 2", null, LocalDate.of(2026, 12, 2), LEADER_ID, LEADER_ID,
				VN_AFTER_MIDNIGHT_INSTANT);
		ReflectionTestUtils.setField(second, "id", 11L);

		given(this.groupAccessService.requireMember(GROUP_ID, ASSIGNEE_ID))
			.willReturn(new GroupMembership(GROUP_ID, ASSIGNEE_ID, GroupRole.MEMBER));
		given(this.taskRepository.findAll(any(Specification.class), any(Pageable.class)))
			.willAnswer(invocation -> new PageImpl<>(List.of(first, second), invocation.getArgument(1), 2))
			.willAnswer(invocation -> new PageImpl<>(List.of(), invocation.getArgument(1), 0));
		given(this.userRepository.findAllById(Set.of(ASSIGNEE_ID, LEADER_ID)))
			.willReturn(List.of(this.leader, this.assignee));

		PageResponse<TaskSummaryResponse> nonEmpty = service.listTasks(GROUP_ID, ASSIGNEE_ID, null, null, null, 0, 20);
		assertThat(nonEmpty.items()).hasSize(2);
		assertThat(nonEmpty.items().get(0).assignee().fullName()).isEqualTo(this.assignee.getFullName());
		assertThat(nonEmpty.items().get(1).assignee().fullName()).isEqualTo(this.leader.getFullName());

		PageResponse<TaskSummaryResponse> empty = service.listTasks(GROUP_ID, ASSIGNEE_ID, "không khớp", null, null, 0,
				20);
		assertThat(empty.items()).isEmpty();
		assertThat(empty.totalItems()).isZero();
		assertThat(empty.totalPages()).isZero();

		// Chỉ nạp users đúng 1 lần cho trang có dữ liệu, không gọi lại khi trang rỗng
		verify(this.userRepository, times(1)).findAllById(any());
	}

	@Test
	@SuppressWarnings("unchecked")
	void listTasksHandlesHugePageOffsetOverflowWithoutCallingFindAll() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		TaskService service = new TaskService(this.taskRepository, this.groupAccessService, this.userRepository,
				fixedClock, this.events);

		given(this.groupAccessService.requireMember(GROUP_ID, ASSIGNEE_ID))
			.willReturn(new GroupMembership(GROUP_ID, ASSIGNEE_ID, GroupRole.MEMBER));
		given(this.taskRepository.count(any(Specification.class))).willReturn(5L);

		PageResponse<TaskSummaryResponse> response = service.listTasks(GROUP_ID, ASSIGNEE_ID, null, null, null,
				Integer.MAX_VALUE, 20);

		assertThat(response.items()).isEmpty();
		assertThat(response.page()).isEqualTo(Integer.MAX_VALUE);
		assertThat(response.size()).isEqualTo(20);
		assertThat(response.totalItems()).isEqualTo(5L);
		assertThat(response.totalPages()).isEqualTo(1);
		verify(this.taskRepository).count(any(Specification.class));
		verify(this.taskRepository, never()).findAll(any(Specification.class), any(Pageable.class));
		verify(this.userRepository, never()).findAllById(any());
	}

	@Test
	void updateTaskStatusAsNonAssigneeMemberChecksExistenceWithoutRowLockAndPreserves404Before403() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		TaskService service = new TaskService(this.taskRepository, this.groupAccessService, this.userRepository,
				fixedClock, this.events);

		given(this.groupAccessService.requireMember(GROUP_ID, ASSIGNEE_ID))
			.willReturn(new GroupMembership(GROUP_ID, ASSIGNEE_ID, GroupRole.MEMBER));
		given(this.taskRepository.findAssigneeIdByIdAndGroupId(TASK_ID, GROUP_ID)).willReturn(Optional.empty());

		assertThatThrownBy(() -> service.updateTaskStatus(GROUP_ID, TASK_ID, ASSIGNEE_ID, TaskStatus.IN_PROGRESS))
			.isInstanceOf(BusinessException.class)
			.satisfies(ex -> {
				BusinessException businessException = (BusinessException) ex;
				assertThat(businessException.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND);
				assertThat(businessException.getMessage()).isEqualTo("Không tìm thấy nhiệm vụ");
			});

		given(this.taskRepository.findAssigneeIdByIdAndGroupId(TASK_ID, GROUP_ID)).willReturn(Optional.of(LEADER_ID));

		assertThatThrownBy(() -> service.updateTaskStatus(GROUP_ID, TASK_ID, ASSIGNEE_ID, TaskStatus.IN_PROGRESS))
			.isInstanceOf(BusinessException.class)
			.satisfies(ex -> {
				BusinessException businessException = (BusinessException) ex;
				assertThat(businessException.getErrorCode()).isEqualTo(CommonErrorCode.FORBIDDEN);
				assertThat(businessException.getMessage())
					.isEqualTo("Chỉ người phụ trách hoặc Trưởng nhóm được cập nhật trạng thái nhiệm vụ");
			});

		verify(this.taskRepository, never()).findByIdAndGroupIdForUpdate(any(), any());
	}

	@Test
	void updateTaskStatusReChecksAssigneeUnderRowLockWhenReassignedConcurrently() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		TaskService service = new TaskService(this.taskRepository, this.groupAccessService, this.userRepository,
				fixedClock, this.events);
		Task reassignedTask = new Task(GROUP_ID, "Nhiệm vụ vừa đổi người", null, LocalDate.of(2026, 11, 30), LEADER_ID,
				LEADER_ID, VN_AFTER_MIDNIGHT_INSTANT);
		ReflectionTestUtils.setField(reassignedTask, "id", TASK_ID);

		given(this.groupAccessService.requireMember(GROUP_ID, ASSIGNEE_ID))
			.willReturn(new GroupMembership(GROUP_ID, ASSIGNEE_ID, GroupRole.MEMBER));
		given(this.taskRepository.findAssigneeIdByIdAndGroupId(TASK_ID, GROUP_ID)).willReturn(Optional.of(ASSIGNEE_ID));
		given(this.taskRepository.findByIdAndGroupIdForUpdate(TASK_ID, GROUP_ID))
			.willReturn(Optional.of(reassignedTask));

		assertThatThrownBy(() -> service.updateTaskStatus(GROUP_ID, TASK_ID, ASSIGNEE_ID, TaskStatus.DONE))
			.isInstanceOf(BusinessException.class)
			.satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));

		assertThat(reassignedTask.getStatus()).isEqualTo(TaskStatus.TODO);
		assertThat(reassignedTask.getUpdatedAt()).isEqualTo(VN_AFTER_MIDNIGHT_INSTANT);
	}

	@Test
	void updateTaskStatusPreservesTimestampWhenUnchangedAndAdvancesMonotonicallyWhenChanged() {
		Instant initialAt = Instant.parse("2026-11-30T08:00:00Z");
		Clock fixedClock = Clock.fixed(initialAt, VIETNAM_ZONE);
		TaskService service = new TaskService(this.taskRepository, this.groupAccessService, this.userRepository,
				fixedClock, this.events);
		Task task = new Task(GROUP_ID, "Cập nhật tiến độ", null, LocalDate.of(2026, 11, 30), ASSIGNEE_ID, LEADER_ID,
				initialAt);
		ReflectionTestUtils.setField(task, "id", TASK_ID);

		given(this.groupAccessService.requireMember(GROUP_ID, ASSIGNEE_ID))
			.willReturn(new GroupMembership(GROUP_ID, ASSIGNEE_ID, GroupRole.MEMBER));
		given(this.taskRepository.findAssigneeIdByIdAndGroupId(TASK_ID, GROUP_ID)).willReturn(Optional.of(ASSIGNEE_ID));
		given(this.taskRepository.findByIdAndGroupIdForUpdate(TASK_ID, GROUP_ID)).willReturn(Optional.of(task));
		given(this.userRepository.findAllById(Set.of(ASSIGNEE_ID, LEADER_ID)))
			.willReturn(List.of(this.leader, this.assignee));

		TaskDetailResponse unchanged = service.updateTaskStatus(GROUP_ID, TASK_ID, ASSIGNEE_ID, TaskStatus.TODO);
		assertThat(unchanged.status()).isEqualTo(TaskStatus.TODO);
		assertThat(unchanged.updatedAt()).isEqualTo(initialAt);

		TaskDetailResponse updated = service.updateTaskStatus(GROUP_ID, TASK_ID, ASSIGNEE_ID, TaskStatus.IN_PROGRESS);
		assertThat(updated.status()).isEqualTo(TaskStatus.IN_PROGRESS);
		assertThat(updated.updatedAt()).isEqualTo(initialAt.plusNanos(1_000));
	}

}
