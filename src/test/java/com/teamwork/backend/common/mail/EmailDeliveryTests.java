package com.teamwork.backend.common.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.config.MailConfig;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.InvitationService;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.group.dto.CreateInvitationRequest;
import com.teamwork.backend.meeting.MeetingService;
import com.teamwork.backend.meeting.dto.ConfirmMeetingRequest;
import com.teamwork.backend.meeting.dto.CreateMeetingRequest;
import com.teamwork.backend.meeting.dto.MeetingDetailResponse;
import com.teamwork.backend.meeting.dto.TimeSlotRequest;
import com.teamwork.backend.notification.DeadlineReminderScheduler;
import com.teamwork.backend.task.Task;
import com.teamwork.backend.task.TaskRepository;
import com.teamwork.backend.task.TaskService;
import com.teamwork.backend.task.TaskStatus;
import com.teamwork.backend.task.dto.CreateTaskRequest;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/** Từ thao tác nghiệp vụ tới email (#34) trên PostgreSQL thật; chỉ {@link JavaMailSender} là bản giả. */
@SpringBootTest(properties = { "app.notifications.deadline-scan-delay=PT24H", "app.mail.host=smtp.test.invalid",
		"app.mail.username=tai-khoan-smtp", "app.mail.password=" + EmailDeliveryTests.SMTP_PASSWORD,
		"app.mail.from=nhom@example.test", "app.mail.frontend-url=https://teamsync.example.test/" })
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class EmailDeliveryTests {

	static final String SMTP_PASSWORD = "mat-khau-smtp-khong-duoc-vao-log";

	private static final String FRONTEND = "https://teamsync.example.test";

	@MockitoBean
	private JavaMailSender mailSender;

	@Autowired
	@Qualifier(MailConfig.MAIL_TASK_EXECUTOR)
	private ThreadPoolTaskExecutor mailExecutor;

	@Autowired
	private MockMvc mvc;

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
	private MeetingService meetingService;

	@Autowired
	private InvitationService invitationService;

	@Autowired
	private DeadlineReminderScheduler scheduler;

	@Autowired
	private TransactionTemplate transactions;

	@Autowired
	private JwtTokenService tokens;

	@Autowired
	private Clock clock;

	private User leader;

	private User member;

	private User colleague;

	private User outsider;

	private WorkGroup group;

	@BeforeEach
	void setUp() {
		clean();
		this.leader = this.users.save(new User("Trần Trưởng Nhóm", "leader-mail@example.test", "test-hash"));
		this.member = this.users.save(new User("Lê Thành Viên", "member-mail@example.test", "test-hash"));
		this.colleague = this.users.save(new User("Phạm Đồng Nghiệp", "colleague-mail@example.test", "test-hash"));
		this.outsider = this.users.save(new User("Võ Được Mời", "outsider-mail@example.test", "test-hash"));
		this.group = this.groups.save(new WorkGroup("Nhóm Đồ án", null));
		this.memberships.save(new GroupMember(this.group, this.leader, GroupRole.LEADER));
		this.memberships.save(new GroupMember(this.group, this.member, GroupRole.MEMBER));
		this.memberships.save(new GroupMember(this.group, this.colleague, GroupRole.MEMBER));
	}

	@AfterEach
	void clean() {
		awaitMailQueue();
		this.jdbc.update("DELETE FROM notifications");
		this.jdbc.update("DELETE FROM invitations");
		this.jdbc.update("DELETE FROM meeting_votes");
		this.jdbc.update("DELETE FROM meeting_participants");
		this.jdbc.update("DELETE FROM meetings");
		this.tasks.deleteAllInBatch();
		this.memberships.deleteAllInBatch();
		this.groups.deleteAllInBatch();
		this.users.deleteAllInBatch();
	}

	@Test
	void invitationSendsOneEmailToInvitee() throws Exception {
		inviteOutsiderThroughApi();

		assertThat(sentEmails()).singleElement().satisfies((email) -> {
			assertThat(email.getTo()).containsExactly("outsider-mail@example.test");
			assertThat(email.getCc()).isNull();
			assertThat(email.getBcc()).isNull();
			assertThat(email.getFrom()).isEqualTo("nhom@example.test");
			assertThat(email.getSubject()).contains("Nhóm Đồ án");
			assertThat(email.getText()).contains("Nhóm Đồ án", "Trần Trưởng Nhóm", FRONTEND + "/invitations");
		});
	}

	@Test
	void assignedTaskSendsEmailButSelfAssignedDoesNot() {
		LocalDate dueDate = today().plusDays(10);
		Long taskId = this.taskService.createTask(this.group.getId(), this.leader.getId(),
				new CreateTaskRequest("Viết báo cáo", null, dueDate, this.member.getId())).id();
		this.taskService.createTask(this.group.getId(), this.leader.getId(),
				new CreateTaskRequest("Tự giao", null, dueDate, this.leader.getId()));

		assertThat(sentEmails()).singleElement().satisfies((email) -> {
			assertThat(email.getTo()).containsExactly("member-mail@example.test");
			assertThat(email.getText()).contains("được giao nhiệm vụ", "Viết báo cáo", "Nhóm Đồ án", format(dueDate),
					FRONTEND + "/groups/" + this.group.getId() + "/tasks/" + taskId);
		});
	}

	@Test
	void deadlineReminderSendsOneEmailEvenWhenSchedulerRunsTwice() {
		Task task = saveTask("Nộp slide", today().plusDays(1));

		this.scheduler.scanDeadlines();
		this.scheduler.scanDeadlines();

		assertThat(sentEmails()).singleElement().satisfies((email) -> {
			assertThat(email.getTo()).containsExactly("member-mail@example.test");
			assertThat(email.getText()).contains("sắp đến hạn", "Nộp slide", "Nhóm Đồ án", format(task.getDueDate()),
					FRONTEND + "/groups/" + this.group.getId() + "/tasks/" + task.getId());
		});
	}

	@Test
	void confirmedMeetingSendsSeparateEmailToEachRecipientInVietnamTime() {
		MeetingDetailResponse meeting = createMeeting("https://meet.example.test/abc");
		assertThat(sentEmails()).as("MEETING_INVITED không sinh email").isEmpty();

		confirm(meeting);

		assertThat(sentEmails()).hasSize(2)
			.allSatisfy((email) -> assertThat(email.getTo()).hasSize(1))
			.allSatisfy((email) -> assertThat(email.getText()).contains("Họp tổng kết", "Nhóm Đồ án",
					"Bắt đầu: 23:30 ngày 14/01/2099 (GMT+7)", "Kết thúc: 00:30 ngày 15/01/2099 (GMT+7)",
					"Liên kết họp: https://meet.example.test/abc",
					FRONTEND + "/groups/" + this.group.getId() + "/meetings/" + meeting.id()))
			.extracting((email) -> email.getTo()[0])
			.containsExactlyInAnyOrder("member-mail@example.test", "colleague-mail@example.test");
	}

	@Test
	void confirmedMeetingWithoutExternalLinkOmitsThatLine() {
		confirm(createMeeting(null));

		assertThat(sentEmails()).hasSize(2)
			.allSatisfy((email) -> assertThat(email.getText()).doesNotContain("Liên kết họp", "null"));
	}

	@Test
	void updatedTaskSendsNoEmail() {
		Task task = saveTask("Có cập nhật", today().plusDays(10));

		this.taskService.updateTaskStatus(this.group.getId(), task.getId(), this.leader.getId(),
				TaskStatus.IN_PROGRESS);

		assertThat(notificationCount("TASK_UPDATED")).isEqualTo(1);
		assertThat(sentEmails()).isEmpty();
	}

	@Test
	void rolledBackTransactionSendsNoEmail() {
		this.transactions.executeWithoutResult((tx) -> {
			this.invitationService.invite(this.group.getId(), this.leader.getId(),
					new CreateInvitationRequest(this.outsider.getEmail()));
			this.taskService.createTask(this.group.getId(), this.leader.getId(),
					new CreateTaskRequest("Bị hủy", null, today(), this.member.getId()));
			tx.setRollbackOnly();
		});

		assertThat(sentEmails()).isEmpty();
	}

	@Test
	void smtpFailureKeepsApiSuccessAndNotificationAndLogsWarning(CapturedOutput output) throws Exception {
		doThrow(new MailAuthenticationException("SMTP từ chối đăng nhập")).when(this.mailSender)
			.send(any(SimpleMailMessage.class));

		inviteOutsiderThroughApi();
		this.mvc.perform(post("/api/groups/" + this.group.getId() + "/tasks").header(AUTHORIZATION, leaderToken())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"title":"Vẫn tạo được","dueDate":"%s","assigneeId":%d}
					""".formatted(today().plusDays(10), this.member.getId()))).andExpect(status().isCreated());
		awaitMailQueue();

		assertThat(notificationCount("TASK_ASSIGNED")).isEqualTo(1);
		Long taskId = this.jdbc.queryForObject("SELECT id FROM tasks", Long.class);
		Long invitationId = this.jdbc.queryForObject("SELECT id FROM invitations", Long.class);
		assertThat(output).contains("WARN")
			.contains("Không gửi được email TASK_ASSIGNED cho đối tượng " + taskId + ", người nhận "
					+ this.member.getId())
			.contains("Không gửi được email GROUP_INVITATION cho đối tượng " + invitationId + ", người nhận "
					+ this.outsider.getId())
			.doesNotContain(SMTP_PASSWORD);
	}

	@Test
	void failureForOneRecipientDoesNotStopOthers() {
		doThrow(new MailSendException("Hộp thư không tồn tại")).when(this.mailSender)
			.send(argThat((SimpleMailMessage email) -> email != null
					&& "member-mail@example.test".equals(email.getTo()[0])));

		confirm(createMeeting(null));

		assertThat(sentEmails()).extracting((email) -> email.getTo()[0])
			.containsExactlyInAnyOrder("member-mail@example.test", "colleague-mail@example.test");
		assertThat(notificationCount("MEETING_CONFIRMED")).isEqualTo(2);
	}

	@Test
	void apiRespondsWhileSmtpIsStillHanging() throws Exception {
		CountDownLatch sending = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		doAnswer((invocation) -> {
			sending.countDown();
			release.await(30, TimeUnit.SECONDS);
			return null;
		}).when(this.mailSender).send(any(SimpleMailMessage.class));
		try {
			inviteOutsiderThroughApi();

			assertThat(sending.await(10, TimeUnit.SECONDS)).isTrue();
			assertThat(release.getCount()).as("API đã trả về khi SMTP còn treo").isEqualTo(1);
		}
		finally {
			release.countDown();
		}
	}

	private void inviteOutsiderThroughApi() throws Exception {
		this.mvc.perform(post("/api/groups/" + this.group.getId() + "/invitations")
			.header(AUTHORIZATION, leaderToken())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"email":"%s"}
					""".formatted(this.outsider.getEmail()))).andExpect(status().isCreated());
	}

	private MeetingDetailResponse createMeeting(String externalLink) {
		return this.meetingService.createMeeting(this.group.getId(), this.leader.getId(),
				new CreateMeetingRequest("Họp tổng kết", null, externalLink,
						List.of(this.member.getId(), this.colleague.getId()),
						List.of(new TimeSlotRequest(OffsetDateTime.parse("2099-01-14T16:30:00Z"),
								OffsetDateTime.parse("2099-01-14T17:30:00Z")))));
	}

	private void confirm(MeetingDetailResponse meeting) {
		Long slotId = this.jdbc.queryForObject("SELECT id FROM meeting_time_slots WHERE meeting_id = ?", Long.class,
				meeting.id());
		this.meetingService.confirmMeeting(this.group.getId(), meeting.id(), this.leader.getId(),
				new ConfirmMeetingRequest(slotId, null));
	}

	private Task saveTask(String title, LocalDate dueDate) {
		return this.tasks.save(new Task(this.group.getId(), title, null, dueDate, this.member.getId(),
				this.leader.getId(), this.clock.instant()));
	}

	/** Mọi email đã đưa cho {@link JavaMailSender}, kể cả lần gửi bị lỗi. */
	private List<SimpleMailMessage> sentEmails() {
		awaitMailQueue();
		return mockingDetails(this.mailSender).getInvocations()
			.stream()
			.map((invocation) -> (SimpleMailMessage) invocation.getArgument(0))
			.toList();
	}

	/**
	 * Chờ các email đã xếp hàng xử lý xong: hàng đợi theo thứ tự, nên khi mọi luồng của bộ gửi cùng tới được rào chắn
	 * thì các việc xếp trước đó đã xong.
	 */
	private void awaitMailQueue() {
		int threads = this.mailExecutor.getCorePoolSize();
		CyclicBarrier barrier = new CyclicBarrier(threads + 1);
		for (int i = 0; i < threads; i++) {
			this.mailExecutor.execute(() -> await(barrier));
		}
		await(barrier);
	}

	private static void await(CyclicBarrier barrier) {
		try {
			barrier.await(20, TimeUnit.SECONDS);
		}
		catch (Exception ex) {
			throw new IllegalStateException("Hàng đợi gửi email không xử lý xong", ex);
		}
	}

	private long notificationCount(String type) {
		return this.jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE type = ?", Long.class, type);
	}

	private LocalDate today() {
		return LocalDate.now(this.clock);
	}

	private static String format(LocalDate date) {
		return DateTimeFormatter.ofPattern("dd/MM/yyyy").format(date);
	}

	private String leaderToken() {
		return "Bearer " + this.tokens.issueAccessToken(this.leader).getTokenValue();
	}

}
