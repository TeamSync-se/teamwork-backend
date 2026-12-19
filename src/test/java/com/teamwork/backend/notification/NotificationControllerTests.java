package com.teamwork.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.meeting.port.MeetingConfirmedEvent;
import com.teamwork.backend.meeting.port.MeetingInvitedEvent;
import com.teamwork.backend.notification.dto.NotificationResponse;
import com.teamwork.backend.task.Task;
import com.teamwork.backend.task.TaskRepository;
import com.teamwork.backend.task.TaskService;
import com.teamwork.backend.task.TaskStatus;
import com.teamwork.backend.task.dto.CreateTaskRequest;
import com.teamwork.backend.task.dto.UpdateTaskRequest;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** REST, tích hợp nhiệm vụ/cuộc họp, rollback, tranh chấp và schema trên PostgreSQL thật. */
@SpringBootTest(properties = "app.notifications.deadline-scan-delay=PT24H")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class NotificationControllerTests {

	private static final Instant NOW = Instant.parse("2026-11-29T17:30:00Z");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JsonMapper json;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private UserRepository users;

	@Autowired
	private WorkGroupRepository groups;

	@Autowired
	private GroupMemberRepository memberships;

	@Autowired
	private TaskRepository tasks;

	@Autowired
	private TaskService taskService;

	@Autowired
	private NotificationService service;

	@MockitoSpyBean
	private NotificationRepository repository;

	@Autowired
	private DeadlineReminderScheduler scheduler;

	@Autowired
	private TransactionTemplate transactions;

	@Autowired
	private ApplicationEventPublisher events;

	@Autowired
	private JwtTokenService tokens;

	@MockitoSpyBean
	private Clock clock;

	@MockitoSpyBean
	private SimpMessagingTemplate messaging;

	private User leader;
	private User member;
	private User colleague;
	private User outsider;
	private WorkGroup group;

	@BeforeEach
	void setUp() {
		clean();
		doReturn(NOW).when(this.clock).instant();
		this.leader = this.users.save(new User("Trưởng nhóm", "leader-notify@example.test", "test-hash"));
		this.member = this.users.save(new User("Người phụ trách", "member-notify@example.test", "test-hash"));
		this.colleague = this.users.save(new User("Người tạo cũ", "other-notify@example.test", "test-hash"));
		this.outsider = this.users.save(new User("Ngoài nhóm", "outside-notify@example.test", "test-hash"));
		this.group = this.groups.save(new WorkGroup("Nhóm thông báo", "Kiểm thử #26"));
		this.memberships.save(new GroupMember(this.group, this.leader, GroupRole.LEADER));
		this.memberships.save(new GroupMember(this.group, this.member, GroupRole.MEMBER));
		this.memberships.save(new GroupMember(this.group, this.colleague, GroupRole.MEMBER));
	}

	@AfterEach
	void clean() {
		this.jdbc.update("DELETE FROM notifications");
		this.jdbc.update("DELETE FROM meeting_votes");
		this.jdbc.update("DELETE FROM meeting_participants");
		this.jdbc.update("DELETE FROM meetings");
		this.tasks.deleteAllInBatch();
		this.memberships.deleteAllInBatch();
		this.groups.deleteAllInBatch();
		this.users.deleteAllInBatch();
	}

	@Test
	void createAndReassignNotifyOnlyNewAssigneeAndNeverActorOrUnchangedAssignee() throws Exception {
		String body = """
				{"title":"Tạo từ API","dueDate":"2026-11-30","assigneeId":%d}
				""".formatted(this.member.getId());
		String response = this.mvc.perform(auth(post("/api/groups/" + this.group.getId() + "/tasks"), this.leader)
				.contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		long id = this.json.readTree(response).get("id").asLong();
		assertThat(recipients(NotificationType.TASK_ASSIGNED)).containsExactly(this.member.getId());

		this.taskService.reassignTask(this.group.getId(), id, this.leader.getId(), this.member.getId());
		assertThat(count()).isEqualTo(1);
		this.taskService.reassignTask(this.group.getId(), id, this.leader.getId(), this.leader.getId());
		assertThat(count()).isEqualTo(1);
		this.taskService.createTask(this.group.getId(), this.leader.getId(),
				new CreateTaskRequest("Tự giao", null, today(), this.leader.getId()));
		assertThat(count()).isEqualTo(1);
		this.taskService.reassignTask(this.group.getId(), id, this.leader.getId(), this.colleague.getId());
		assertThat(recipients(NotificationType.TASK_ASSIGNED))
			.containsExactly(this.member.getId(), this.colleague.getId());
	}

	@Test
	void statusAndDueDateChangesSelectRecipientsDeduplicateAndIgnoreUnchangedOrTextOnlyUpdates() {
		Task task = task(this.member, this.colleague, today());
		this.taskService.updateTaskStatus(this.group.getId(), task.getId(), this.leader.getId(), TaskStatus.IN_PROGRESS);
		assertThat(recipients(NotificationType.TASK_UPDATED))
			.containsExactlyInAnyOrder(this.member.getId(), this.colleague.getId());
		this.taskService.updateTaskStatus(this.group.getId(), task.getId(), this.leader.getId(), TaskStatus.IN_PROGRESS);
		assertThat(count()).isEqualTo(2);
		this.taskService.updateTaskStatus(this.group.getId(), task.getId(), this.member.getId(), TaskStatus.DONE);
		assertThat(recipients(NotificationType.TASK_UPDATED))
			.containsExactlyInAnyOrder(this.member.getId(), this.colleague.getId(), this.colleague.getId());

		this.jdbc.update("DELETE FROM notifications");
		this.taskService.updateTask(this.group.getId(), task.getId(), this.leader.getId(),
				new UpdateTaskRequest(true, "Tên mới", true, "Mô tả mới", false, null));
		this.taskService.updateTask(this.group.getId(), task.getId(), this.leader.getId(),
				new UpdateTaskRequest(false, null, false, null, true, today()));
		assertThat(count()).isZero();
		this.taskService.updateTask(this.group.getId(), task.getId(), this.leader.getId(),
				new UpdateTaskRequest(false, null, false, null, true, today().plusDays(1)));
		assertThat(recipients(NotificationType.TASK_UPDATED))
			.containsExactlyInAnyOrder(this.member.getId(), this.colleague.getId());

		this.jdbc.update("DELETE FROM notifications");
		Task sameRecipient = task(this.member, this.member, today());
		this.taskService.updateTaskStatus(this.group.getId(), sameRecipient.getId(), this.leader.getId(), TaskStatus.DONE);
		assertThat(recipients(NotificationType.TASK_UPDATED)).containsExactly(this.member.getId());
	}

	@Test
	void removedAssigneeAndCreatorAreSkippedWithoutBreakingTaskUpdate() {
		Task task = task(this.member, this.colleague, today());
		this.jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.group.getId(), this.member.getId());
		this.taskService.updateTaskStatus(this.group.getId(), task.getId(), this.leader.getId(), TaskStatus.DONE);
		assertThat(recipients(NotificationType.TASK_UPDATED)).containsExactly(this.colleague.getId());
		this.jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.group.getId(), this.colleague.getId());
		this.taskService.updateTaskStatus(this.group.getId(), task.getId(), this.leader.getId(), TaskStatus.TODO);
		assertThat(count()).isEqualTo(1);
	}

	@Test
	void rollbackCreatesNothingAndCommittedEventsKeepTheirOriginalAssigneeAndTitle() {
		Task task = task(this.leader, this.leader, today());
		this.transactions.executeWithoutResult(tx -> {
			this.taskService.reassignTask(this.group.getId(), task.getId(), this.leader.getId(), this.member.getId());
			assertThat(count()).isZero();
			tx.setRollbackOnly();
		});
		assertThat(count()).isZero();

		this.transactions.executeWithoutResult(tx -> {
			this.taskService.reassignTask(this.group.getId(), task.getId(), this.leader.getId(), this.member.getId());
			this.taskService.updateTask(this.group.getId(), task.getId(), this.leader.getId(),
					new UpdateTaskRequest(true, "Tên sau lần giao đầu", false, null, false, null));
			this.taskService.reassignTask(this.group.getId(), task.getId(), this.leader.getId(), this.colleague.getId());
			assertThat(count()).isZero();
		});
		assertThat(recipients(NotificationType.TASK_ASSIGNED))
			.containsExactly(this.member.getId(), this.colleague.getId());
		List<String> content = this.jdbc.queryForList("SELECT content FROM notifications ORDER BY id", String.class);
		assertThat(content.getFirst()).contains("Nhiệm vụ kiểm thử").doesNotContain("Tên sau lần giao đầu");
		assertThat(content.getLast()).contains("Tên sau lần giao đầu");
	}

	@Test
	void brokerFailurePreservesNotificationAndTaskResponse() {
		doThrow(new IllegalStateException("Broker giả đang ngoại tuyến")).when(this.messaging)
			.convertAndSendToUser(anyString(), eq("/queue/notifications"), any(NotificationResponse.class));
		this.taskService.createTask(this.group.getId(), this.leader.getId(),
				new CreateTaskRequest("Vẫn lưu được", null, today(), this.member.getId()));
		assertThat(count()).isEqualTo(1);
		assertThat(this.tasks.count()).isEqualTo(1);
	}

	@Test
	void notificationTransactionFailureDoesNotUndoTaskAndNeverBroadcastsRolledBackRows() {
		Task task = task(this.member, this.colleague, today());
		AtomicInteger attempts = new AtomicInteger();
		AtomicReference<Long> insertedId = new AtomicReference<>();
		doAnswer(invocation -> {
			if (attempts.incrementAndGet() == 1) {
				Object result = invocation.callRealMethod();
				insertedId.set(this.jdbc.queryForObject("SELECT id FROM notifications WHERE target_id = ?",
						Long.class, task.getId()));
				assertThat(count()).as("lần ghi đầu đã INSERT trong giao dịch thông báo").isEqualTo(1);
				return result;
			}
			assertThat(count()).as("bản ghi đầu vẫn tồn tại trước khi lần ghi thứ hai lỗi").isEqualTo(1);
			throw new DataAccessResourceFailureException("Không thể lưu thông báo thứ hai");
		}).when(this.repository)
			.insert(anyLong(), eq(this.group.getId()), eq(NotificationType.TASK_UPDATED),
					eq(NotificationTargetType.TASK), eq(task.getId()), anyString(), any(Instant.class));
		this.taskService.updateTaskStatus(this.group.getId(), task.getId(), this.leader.getId(), TaskStatus.DONE);
		assertThat(attempts.get()).isEqualTo(2);
		assertThat(insertedId.get()).isNotNull();
		assertThat(this.tasks.findById(task.getId()).orElseThrow().getStatus()).isEqualTo(TaskStatus.DONE);
		assertThat(count()).as("bản ghi đã INSERT cũng phải rollback").isZero();
		verify(this.messaging, never()).convertAndSendToUser(anyString(), eq("/queue/notifications"),
				any(NotificationResponse.class));
	}

	@Test
	void sourceMustExistAndBelongToTheNotificationGroup() {
		Task task = task(this.member, this.leader, today());
		WorkGroup anotherGroup = this.groups.save(new WorkGroup("Nhóm khác", null));
		this.memberships.save(new GroupMember(anotherGroup, this.member, GroupRole.MEMBER));
		this.service.createNotifications(anotherGroup.getId(), NotificationType.TASK_ASSIGNED,
				NotificationTargetType.TASK, task.getId(), task.getTitle(), Set.of(this.member.getId()));
		this.service.createNotifications(this.group.getId(), NotificationType.TASK_ASSIGNED,
				NotificationTargetType.TASK, Long.MAX_VALUE, "Không tồn tại", Set.of(this.member.getId()));
		this.service.createNotifications(this.group.getId(), NotificationType.MEETING_INVITED,
				NotificationTargetType.MEETING, Long.MAX_VALUE, "Không tồn tại", Set.of(this.member.getId()));
		assertThat(count()).isZero();
	}

	@Test
	void schedulerUsesVietnamDayBoundariesAndSkipsDoneOverdueFutureAndRemovedAssignees() {
		task(this.member, this.leader, today());
		task(this.member, this.leader, today().plusDays(1));
		task(this.member, this.leader, today().minusDays(1));
		task(this.member, this.leader, today().plusDays(2));
		Task done = task(this.member, this.leader, today());
		this.jdbc.update("UPDATE tasks SET status = 'DONE' WHERE id = ?", done.getId());
		Task removed = task(this.colleague, this.leader, today());
		this.jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.group.getId(), this.colleague.getId());
		this.scheduler.scanDeadlines();
		this.scheduler.scanDeadlines();
		assertThat(count()).isEqualTo(2);
		assertThat(recipients(NotificationType.TASK_DEADLINE_SOON))
			.containsExactly(this.member.getId(), this.member.getId());
		assertThat(this.jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE target_id = ?",
				Long.class, removed.getId())).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = { "DONE", "OVERDUE", "FUTURE", "REMOVED_ASSIGNEE" })
	void schedulerRechecksCandidatesChangedBeforeProcessing(String change) {
		LocalDate scanDate = today();
		Task task = task(this.member, this.leader, scanDate);
		List<NotificationRepository.DeadlineTask> candidates = this.repository.findDeadlineCandidates(scanDate);
		assertThat(candidates).containsExactly(new NotificationRepository.DeadlineTask(task.getId(), this.group.getId()));
		switch (change) {
			case "DONE" -> this.jdbc.update("UPDATE tasks SET status = 'DONE' WHERE id = ?", task.getId());
			case "OVERDUE" -> this.jdbc.update("UPDATE tasks SET due_date = ? WHERE id = ?",
					scanDate.minusDays(1), task.getId());
			case "FUTURE" -> this.jdbc.update("UPDATE tasks SET due_date = ? WHERE id = ?",
					scanDate.plusDays(2), task.getId());
			case "REMOVED_ASSIGNEE" -> this.jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
					this.group.getId(), this.member.getId());
			default -> throw new IllegalArgumentException("Thay đổi không được kiểm thử: " + change);
		}
		// Scheduler nhận lại snapshot đã chọn, bước xử lý phải nạp và kiểm tra dữ liệu mới nhất.
		doReturn(candidates).when(this.repository).findDeadlineCandidates(scanDate);
		this.scheduler.scanDeadlines();
		assertThat(count()).isZero();
		verify(this.messaging, never()).convertAndSendToUser(anyString(), eq("/queue/notifications"),
				any(NotificationResponse.class));
	}

	@Test
	void schedulerNotifiesOnlyNewAssigneeWhenAssignmentChangesAfterCandidateSelection() {
		LocalDate scanDate = today();
		Task task = task(this.member, this.leader, scanDate);
		List<NotificationRepository.DeadlineTask> candidates = this.repository.findDeadlineCandidates(scanDate);
		assertThat(candidates).containsExactly(new NotificationRepository.DeadlineTask(task.getId(), this.group.getId()));
		this.jdbc.update("UPDATE tasks SET assignee_id = ? WHERE id = ?", this.colleague.getId(), task.getId());
		doReturn(candidates).when(this.repository).findDeadlineCandidates(scanDate);
		this.scheduler.scanDeadlines();
		this.scheduler.scanDeadlines();
		assertThat(recipients(NotificationType.TASK_DEADLINE_SOON)).containsExactly(this.colleague.getId());
	}

	@Test
	void concurrentDeadlineRunsDoNotDuplicateAndReassignmentAllowsOneReminderForNewAssignee() throws Exception {
		Task task = task(this.member, this.leader, today());
		try (var executor = Executors.newFixedThreadPool(4)) {
			CountDownLatch start = new CountDownLatch(1);
			var futures = new ArrayList<java.util.concurrent.Future<?>>();
			for (int i = 0; i < 4; i++) {
				futures.add(executor.submit(() -> {
					start.await(5, TimeUnit.SECONDS);
					this.service.remindDeadline(task.getId(), this.group.getId());
					return null;
				}));
			}
			start.countDown();
			for (var future : futures) {
				future.get(15, TimeUnit.SECONDS);
			}
		}
		assertThat(recipients(NotificationType.TASK_DEADLINE_SOON)).containsExactly(this.member.getId());
		this.taskService.updateTask(this.group.getId(), task.getId(), this.leader.getId(),
				new UpdateTaskRequest(false, null, false, null, true, today().plusDays(1)));
		this.service.remindDeadline(task.getId(), this.group.getId());
		assertThat(recipients(NotificationType.TASK_DEADLINE_SOON)).containsExactly(this.member.getId());
		this.taskService.reassignTask(this.group.getId(), task.getId(), this.leader.getId(), this.colleague.getId());
		this.service.remindDeadline(task.getId(), this.group.getId());
		assertThat(recipients(NotificationType.TASK_DEADLINE_SOON))
			.containsExactly(this.member.getId(), this.colleague.getId());
	}

	@Test
	void listPaginatesFiltersAndHidesOtherRecipientsAndFormerGroups() throws Exception {
		Task task = task(this.member, this.leader, today());
		long first = insert(this.member, task, NOW);
		long second = insert(this.member, task, NOW);
		insert(this.member, task, NOW.plusSeconds(1));
		insert(this.leader, task, NOW.plusSeconds(2));
		WorkGroup formerGroup = this.groups.save(new WorkGroup("Nhóm đã rời", null));
		this.memberships.save(new GroupMember(formerGroup, this.member, GroupRole.MEMBER));
		Task formerTask = this.tasks.save(new Task(formerGroup.getId(), "Lịch sử", null, today(),
				this.member.getId(), this.member.getId(), NOW));
		insert(this.member, formerTask, NOW);
		this.jdbc.update("DELETE FROM group_members WHERE group_id = ?", formerGroup.getId());
		this.service.markRead(this.member.getId(), second);

		this.mvc.perform(auth(get("/api/notifications").param("size", "2"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(2)))
			.andExpect(jsonPath("$.totalItems").value(3)).andExpect(jsonPath("$.totalPages").value(2))
			.andExpect(jsonPath("$.items[1].id").value(second))
			.andExpect(jsonPath("$.items[0].*", hasSize(9)))
			.andExpect(jsonPath("$.items[0].readAt").value(nullValue()))
			.andExpect(jsonPath("$.items[0].isRead").value(false));
		this.mvc.perform(auth(get("/api/notifications").param("page", "1").param("size", "2"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(first));
		this.mvc.perform(auth(get("/api/notifications").param("isRead", "true"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].id").value(second));
		this.mvc.perform(auth(get("/api/notifications").param("isRead", "false"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(2));
		this.mvc.perform(auth(get("/api/notifications").param("page", "2147483647").param("size", "100"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)))
			.andExpect(jsonPath("$.totalItems").value(3));
		this.mvc.perform(auth(get("/api/notifications"), this.outsider))
			.andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(0))
			.andExpect(jsonPath("$.totalPages").value(0));
	}

	@Test
	void readingIsIdempotentAndReadAllCountsOnlyVisibleUnreadRows() throws Exception {
		Task task = task(this.member, this.leader, today());
		long id = insert(this.member, task, NOW);
		insert(this.member, task, NOW);
		long leadersId = insert(this.leader, task, NOW);
		String firstResponse = this.mvc.perform(auth(patch("/api/notifications/" + id + "/read"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.isRead").value(true))
			.andExpect(jsonPath("$.readAt").value("2026-11-29T17:30:00Z"))
			.andReturn().getResponse().getContentAsString();
		doReturn(NOW.plusSeconds(10)).when(this.clock).instant();
		String secondResponse = this.mvc.perform(auth(patch("/api/notifications/" + id + "/read"), this.member))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		assertThat(this.json.readTree(secondResponse)).isEqualTo(this.json.readTree(firstResponse));
		this.mvc.perform(auth(patch("/api/notifications/read-all"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.updatedCount").value(1));
		this.mvc.perform(auth(patch("/api/notifications/read-all"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.updatedCount").value(0));
		assertThat(this.jdbc.queryForObject("SELECT is_read FROM notifications WHERE id = ?",
				Boolean.class, leadersId)).isFalse();
	}

	@Test
	void concurrentSingleReadsKeepTimestampOfFirstCommittedUpdate() throws Exception {
		Task task = task(this.member, this.leader, today());
		long id = insert(this.member, task, NOW);
		CountDownLatch firstUpdated = new CountDownLatch(1);
		CountDownLatch releaseFirst = new CountDownLatch(1);
		CountDownLatch secondStarted = new CountDownLatch(1);
		AtomicInteger firstPid = new AtomicInteger();
		AtomicInteger secondPid = new AtomicInteger();
		try (var executor = Executors.newFixedThreadPool(2)) {
			try {
				var first = executor.submit(() -> this.transactions.execute(tx -> {
					firstPid.set(this.jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
					NotificationResponse response = this.service.markRead(this.member.getId(), id);
					firstUpdated.countDown();
					awaitLatch(releaseFirst);
					return response;
				}));
				assertThat(firstUpdated.await(10, TimeUnit.SECONDS)).as("lượt đầu cập nhật nhưng chưa commit").isTrue();
				doReturn(NOW.plusSeconds(10)).when(this.clock).instant();
				var second = executor.submit(() -> this.transactions.execute(tx -> {
					secondPid.set(this.jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
					secondStarted.countDown();
					return this.service.markRead(this.member.getId(), id);
				}));
				assertThat(secondStarted.await(10, TimeUnit.SECONDS)).isTrue();
				awaitDatabaseBlocker(secondPid.get(), firstPid.get());
				assertThat(second.isDone()).as("lượt sau phải chờ khóa của giao dịch đầu").isFalse();
				releaseFirst.countDown();
				NotificationResponse firstResponse = first.get(15, TimeUnit.SECONDS);
				NotificationResponse secondResponse = second.get(15, TimeUnit.SECONDS);
				assertThat(firstResponse.readAt()).isEqualTo(NOW);
				assertThat(secondResponse).isEqualTo(firstResponse);
				assertThat(this.jdbc.queryForObject("SELECT read_at FROM notifications WHERE id = ?",
						Timestamp.class, id).toInstant()).isEqualTo(NOW);
			}
			finally {
				releaseFirst.countDown();
				executor.shutdownNow();
			}
		}
	}

	@Test
	void concurrentReadAllCountsEachRowOnceAndKeepsPreviouslyReadTimestamp() throws Exception {
		Task task = task(this.member, this.leader, today());
		long id = insert(this.member, task, NOW);
		this.service.markRead(this.member.getId(), id);
		for (int i = 0; i < 3; i++) {
			insert(this.member, task, NOW);
		}
		doReturn(NOW.plusSeconds(20)).when(this.clock).instant();
		try (var executor = Executors.newFixedThreadPool(2)) {
			CountDownLatch start = new CountDownLatch(1);
			var first = executor.submit(() -> {
				start.await(5, TimeUnit.SECONDS);
				return this.service.markAllRead(this.member.getId()).updatedCount();
			});
			var second = executor.submit(() -> {
				start.await(5, TimeUnit.SECONDS);
				return this.service.markAllRead(this.member.getId()).updatedCount();
			});
			start.countDown();
			assertThat(first.get(15, TimeUnit.SECONDS) + second.get(15, TimeUnit.SECONDS)).isEqualTo(3);
		}
		assertThat(this.service.markRead(this.member.getId(), id).readAt()).isEqualTo(NOW);
		assertThat(this.jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE read_at = ?",
				Long.class, Timestamp.from(NOW.plusSeconds(20)))).isEqualTo(3);
	}

	@Test
	void currentGroupMemberCannotReadAnotherRecipientsNotificationEvenWhenAlreadyRead() throws Exception {
		Task task = task(this.member, this.leader, today());
		long ownId = insert(this.member, task, NOW);
		long foreignId = insert(this.leader, task, NOW);
		this.mvc.perform(auth(get("/api/notifications"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)))
			.andExpect(jsonPath("$.items[0].id").value(ownId));
		this.mvc.perform(auth(patch("/api/notifications/" + foreignId + "/read"), this.member))
			.andExpect(status().isNotFound()).andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy thông báo"))
			.andExpect(jsonPath("$.errors").doesNotExist());
		assertThat(this.jdbc.queryForMap("SELECT is_read, read_at FROM notifications WHERE id = ?", foreignId))
			.containsEntry("is_read", false).containsEntry("read_at", null);

		this.service.markRead(this.leader.getId(), foreignId);
		var foreignBefore = this.jdbc.queryForMap("SELECT * FROM notifications WHERE id = ?", foreignId);
		doReturn(NOW.plusSeconds(10)).when(this.clock).instant();
		this.mvc.perform(auth(patch("/api/notifications/" + foreignId + "/read"), this.member))
			.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy thông báo"));
		assertThat(this.jdbc.queryForMap("SELECT * FROM notifications WHERE id = ?", foreignId)).isEqualTo(foreignBefore);
		this.mvc.perform(auth(patch("/api/notifications/" + ownId + "/read"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.isRead").value(true));
	}

	@Test
	void readAllUpdatesEveryPageAcrossCurrentGroupsAndPreservesExcludedRows() throws Exception {
		Task firstTask = task(this.member, this.leader, today());
		WorkGroup anotherGroup = joinedGroup("Nhóm đang tham gia thứ hai");
		WorkGroup formerGroup = joinedGroup("Nhóm đã rời");
		Task secondTask = this.tasks.save(new Task(anotherGroup.getId(), "Nhiệm vụ nhóm thứ hai", null, today(),
				this.member.getId(), this.leader.getId(), NOW));
		Task formerTask = this.tasks.save(new Task(formerGroup.getId(), "Nhiệm vụ nhóm cũ", null, today(),
				this.member.getId(), this.leader.getId(), NOW));
		List<Long> unreadIds = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			unreadIds.add(insert(this.member, firstTask, NOW));
		}
		for (int i = 0; i < 7; i++) {
			unreadIds.add(insert(this.member, secondTask, NOW));
		}
		long oldReadId = insert(this.member, firstTask, NOW.minusSeconds(60));
		this.service.markRead(this.member.getId(), oldReadId);
		var oldReadBefore = this.jdbc.queryForMap("SELECT * FROM notifications WHERE id = ?", oldReadId);
		long hiddenFirst = insert(this.member, formerTask, NOW);
		long hiddenSecond = insert(this.member, formerTask, NOW);
		long foreignId = insert(this.leader, firstTask, NOW);
		this.jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				formerGroup.getId(), this.member.getId());
		String excludedRowsSql = "SELECT * FROM notifications WHERE id IN (?, ?, ?) ORDER BY id";
		var excludedBefore = this.jdbc.queryForList(excludedRowsSql, hiddenFirst, hiddenSecond, foreignId);

		this.mvc.perform(auth(get("/api/notifications").param("isRead", "false"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(20)))
			.andExpect(jsonPath("$.totalItems").value(27)).andExpect(jsonPath("$.totalPages").value(2));
		this.mvc.perform(auth(get("/api/notifications").param("isRead", "false").param("page", "1"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(7)));
		doReturn(NOW.plusSeconds(20)).when(this.clock).instant();
		this.mvc.perform(auth(patch("/api/notifications/read-all"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.updatedCount").value(27));
		assertThat(this.jdbc.queryForList("SELECT id FROM notifications WHERE is_read = TRUE AND read_at = ?",
				Long.class, Timestamp.from(NOW.plusSeconds(20)))).containsExactlyInAnyOrderElementsOf(unreadIds);
		assertThat(this.jdbc.queryForMap("SELECT * FROM notifications WHERE id = ?", oldReadId)).isEqualTo(oldReadBefore);
		assertThat(this.jdbc.queryForList(excludedRowsSql, hiddenFirst, hiddenSecond, foreignId)).isEqualTo(excludedBefore);
		this.mvc.perform(auth(patch("/api/notifications/read-all"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.updatedCount").value(0));
		this.mvc.perform(auth(get("/api/notifications").param("isRead", "false"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.totalItems").value(0));
	}

	@Test
	void markReadRejectsForeignMissingAndFormerGroupIdsWithIdentical404() throws Exception {
		Task task = task(this.member, this.leader, today());
		long memberId = insert(this.member, task, NOW);
		long foreignId = insert(this.leader, task, NOW);
		this.jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.group.getId(), this.member.getId());
		for (long id : new long[] { memberId, foreignId, 0L, -1L, Long.MAX_VALUE }) {
			this.mvc.perform(auth(patch("/api/notifications/" + id + "/read"), this.member))
				.andExpect(status().isNotFound())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.detail").value("Không tìm thấy thông báo"))
				.andExpect(jsonPath("$.errors").doesNotExist());
		}
		this.mvc.perform(auth(patch("/api/notifications/read-all"), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.updatedCount").value(0));
		assertThat(this.jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE is_read = TRUE", Long.class)).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "0", "1", "yes", "no", "on", "off", "TRUE", "False", "", " true " })
	void isReadAcceptsOnlyExactBooleanLiterals(String value) throws Exception {
		this.mvc.perform(auth(get("/api/notifications").param("isRead", value), this.member))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
	}

	@Test
	void validatesPaginationTypesAndAuthenticationBeforeDataAccess() throws Exception {
		for (String[] invalid : new String[][] { {"page","-1"}, {"size","0"}, {"size","101"} }) {
			this.mvc.perform(auth(get("/api/notifications").param(invalid[0], invalid[1]), this.member))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.errors[0].field").value(invalid[0]));
		}
		for (String[] invalid : new String[][] { {"page","x"}, {"page","2147483648"}, {"size","1.2"} }) {
			this.mvc.perform(auth(get("/api/notifications").param(invalid[0], invalid[1]), this.member))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		}
		this.mvc.perform(auth(get("/api/notifications").param("page", "").param("size", ""), this.member))
			.andExpect(status().isOk()).andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(20));
		for (String id : List.of("abc", "9223372036854775808")) {
			this.mvc.perform(auth(patch("/api/notifications/" + id + "/read"), this.member))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		}
		for (MockHttpServletRequestBuilder request : List.of(
				get("/api/notifications").param("page", "-1"),
				patch("/api/notifications/x/read"), patch("/api/notifications/read-all"))) {
			this.mvc.perform(request).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		}
		this.mvc.perform(get("/api/notifications").header(AUTHORIZATION, "Bearer invalid-test-token"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void meetingPortsSaveBothEventTypesAndSkipRemovedRecipients() {
		Long meetingId = this.jdbc.queryForObject("""
				INSERT INTO meetings (group_id, creator_id, title, status, created_at, updated_at)
				VALUES (?, ?, 'Cuộc họp', 'VOTING', ?, ?) RETURNING id
				""", Long.class, this.group.getId(), this.leader.getId(), Timestamp.from(NOW), Timestamp.from(NOW));
		this.jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.group.getId(), this.colleague.getId());
		this.transactions.executeWithoutResult(tx -> this.events.publishEvent(new MeetingInvitedEvent(
				meetingId, this.group.getId(), "Cuộc họp", this.leader.getId(), this.leader.getFullName(),
				Set.of(this.member.getId(), this.colleague.getId()))));
		this.transactions.executeWithoutResult(tx -> this.events.publishEvent(new MeetingConfirmedEvent(
				meetingId, this.group.getId(), "Cuộc họp", 1L, NOW, NOW.plusSeconds(3600),
				this.leader.getId(), this.leader.getFullName(), Set.of(this.member.getId()))));
		assertThat(recipients(NotificationType.MEETING_INVITED)).containsExactly(this.member.getId());
		assertThat(recipients(NotificationType.MEETING_CONFIRMED)).containsExactly(this.member.getId());
		assertThat(this.jdbc.queryForList("SELECT DISTINCT target_type FROM notifications", String.class))
			.containsExactly("MEETING");
	}

	@Test
	void migrationEnforcesChecksForeignKeysPartialUniquenessAndGroupCascade() {
		Task task = task(this.member, this.leader, today());
		Notification reminder = this.repository.insert(this.member.getId(), this.group.getId(),
				NotificationType.TASK_DEADLINE_SOON, NotificationTargetType.TASK, task.getId(), "Nhắc hạn", NOW).orElseThrow();
		assertThat(this.repository.insert(this.member.getId(), this.group.getId(), NotificationType.TASK_DEADLINE_SOON,
				NotificationTargetType.TASK, task.getId(), "Nhắc lần hai", NOW)).isEmpty();
		assertThat(this.jdbc.queryForObject("SELECT is_read FROM notifications WHERE id = ?",
				Boolean.class, reminder.id())).isFalse();
		for (String assignment : List.of("type = 'INVALID'", "target_type = 'MEETING'", "content = '   '",
				"is_read = TRUE", "read_at = NOW()", "recipient_id = -1", "group_id = -1")) {
			assertThatThrownBy(() -> this.jdbc.update("UPDATE notifications SET " + assignment + " WHERE id = ?", reminder.id()))
				.isInstanceOf(DataIntegrityViolationException.class);
		}
		assertThat(this.jdbc.queryForObject("""
				SELECT COUNT(*) FROM pg_indexes WHERE tablename = 'notifications'
				AND indexname IN ('notifications_recipient_read_created_idx', 'notifications_deadline_recipient_task_idx')
				""", Long.class)).isEqualTo(2);
		this.jdbc.update("DELETE FROM group_members WHERE group_id = ?", this.group.getId());
		this.jdbc.update("DELETE FROM work_groups WHERE id = ?", this.group.getId());
		assertThat(count()).isZero();
	}

	private LocalDate today() {
		return LocalDate.now(this.clock);
	}

	private WorkGroup joinedGroup(String name) {
		WorkGroup joined = this.groups.save(new WorkGroup(name, null));
		this.memberships.save(new GroupMember(joined, this.leader, GroupRole.LEADER));
		this.memberships.save(new GroupMember(joined, this.member, GroupRole.MEMBER));
		return joined;
	}

	private static void awaitLatch(CountDownLatch latch) {
		try {
			assertThat(latch.await(10, TimeUnit.SECONDS)).as("chờ giao dịch kiểm thử được cho phép commit").isTrue();
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Luồng kiểm thử bị ngắt", ex);
		}
	}

	private void awaitDatabaseBlocker(int waitingPid, int blockingPid) throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		do {
			if (Boolean.TRUE.equals(this.jdbc.queryForObject("SELECT ? = ANY(pg_blocking_pids(?))",
					Boolean.class, blockingPid, waitingPid))) {
				return;
			}
			TimeUnit.MILLISECONDS.sleep(20);
		} while (System.nanoTime() < deadline);
		throw new AssertionError("Lượt đánh dấu sau chưa chờ khóa của giao dịch đầu trong PostgreSQL");
	}

	private Task task(User assignee, User creator, LocalDate dueDate) {
		return this.tasks.save(new Task(this.group.getId(), "Nhiệm vụ kiểm thử", null, dueDate,
				assignee.getId(), creator.getId(), NOW));
	}

	private long insert(User recipient, Task task, Instant createdAt) {
		return this.repository.insert(recipient.getId(), task.getGroupId(), NotificationType.TASK_ASSIGNED,
				NotificationTargetType.TASK, task.getId(), "Thông báo kiểm thử", createdAt).orElseThrow().id();
	}

	private long count() {
		return this.jdbc.queryForObject("SELECT COUNT(*) FROM notifications", Long.class);
	}

	private List<Long> recipients(NotificationType type) {
		return this.jdbc.queryForList("SELECT recipient_id FROM notifications WHERE type = ? ORDER BY id",
				Long.class, type.name());
	}

	private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request, User user) {
		return request.header(AUTHORIZATION, "Bearer " + this.tokens.issueAccessToken(user).getTokenValue());
	}
}
