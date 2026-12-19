package com.teamwork.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.config.websocket.StompSubscribeTracker;
import com.teamwork.backend.config.websocket.StompTestClient;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.task.TaskService;
import com.teamwork.backend.task.dto.CreateTaskRequest;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Kết nối STOMP thật để chứng minh kênh riêng và payload khớp REST. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "app.notifications.deadline-scan-delay=PT24H")
@Import({ TestcontainersConfiguration.class, StompSubscribeTracker.Config.class })
class NotificationRealtimeTests {

	@LocalServerPort
	private int port;

	@Autowired
	private UserRepository users;

	@Autowired
	private WorkGroupRepository groups;

	@Autowired
	private GroupMemberRepository memberships;

	@Autowired
	private TaskService tasks;

	@Autowired
	private NotificationService notifications;

	@Autowired
	private JwtTokenService tokens;

	@Autowired
	private Clock clock;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private StompSubscribeTracker subscriptions;

	@Autowired
	private JsonMapper json;

	@Autowired
	private TransactionTemplate transactions;

	@Test
	void privateChannelDeliversToRecipientsSessionsOnlyAndPayloadMatchesRest() throws Exception {
		User leader = this.users.save(new User("Trưởng nhóm", "stomp-notification-leader@example.test", "test-hash"));
		User recipient = this.users.save(new User("Người nhận", "stomp-notification-user@example.test", "test-hash"));
		User outsider = this.users.save(new User("Người khác", "stomp-notification-other@example.test", "test-hash"));
		WorkGroup group = this.groups.save(new WorkGroup("Nhóm realtime thông báo", null));
		this.memberships.save(new GroupMember(group, leader, GroupRole.LEADER));
		this.memberships.save(new GroupMember(group, recipient, GroupRole.MEMBER));
		StompTestClient client = new StompTestClient(this.port, "http://localhost:3000");
		try {
			this.subscriptions.clear();
			var firstSession = client.connect(this.tokens.issueAccessToken(recipient).getTokenValue());
			var secondSession = client.connect(this.tokens.issueAccessToken(recipient).getTokenValue());
			var outsiderSession = client.connect(this.tokens.issueAccessToken(outsider).getTokenValue());
			var firstInbox = client.subscribe(firstSession, "/user/queue/notifications");
			assertThat(this.subscriptions.awaitNext(Duration.ofSeconds(5))).isNotNull();
			var secondInbox = client.subscribe(secondSession, "/user/queue/notifications");
			assertThat(this.subscriptions.awaitNext(Duration.ofSeconds(5))).isNotNull();
			var outsiderInbox = client.subscribe(outsiderSession, "/user/queue/notifications");
			assertThat(this.subscriptions.awaitNext(Duration.ofSeconds(5))).isNotNull();

			this.transactions.executeWithoutResult(tx -> {
				this.tasks.createTask(group.getId(), leader.getId(), new CreateTaskRequest(
						"Thông báo qua kênh cá nhân", null, LocalDate.now(this.clock).plusDays(1), recipient.getId()));
				assertThat(firstInbox).isEmpty();
				assertThat(this.jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE group_id = ?",
						Long.class, group.getId())).isZero();
			});
			String first = firstInbox.poll(5, TimeUnit.SECONDS);
			String second = secondInbox.poll(5, TimeUnit.SECONDS);
			assertThat(first).isNotNull();
			assertThat(second).isNotNull();
			assertThat(this.json.readTree(first)).isEqualTo(this.json.readTree(second));
			assertThat(this.json.readTree(first).size()).isEqualTo(9);
			var response = this.notifications.list(recipient.getId(), false, 0, 20).items().getFirst();
			assertThat(this.json.readTree(first)).isEqualTo(this.json.readTree(this.json.writeValueAsString(response)));
			assertThat(outsiderInbox.poll(300, TimeUnit.MILLISECONDS)).isNull();

			this.jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
					group.getId(), recipient.getId());
			Long taskId = this.jdbc.queryForObject("SELECT id FROM tasks WHERE group_id = ?", Long.class, group.getId());
			this.notifications.createNotifications(group.getId(), NotificationType.TASK_UPDATED,
					NotificationTargetType.TASK, taskId, "Đã mất quyền", Set.of(recipient.getId()));
			assertThat(firstInbox.poll(300, TimeUnit.MILLISECONDS)).isNull();
			assertThat(this.notifications.list(recipient.getId(), null, 0, 20).totalItems()).isZero();
		}
		finally {
			client.close();
			this.jdbc.update("DELETE FROM work_groups WHERE id = ?", group.getId());
			this.users.deleteAllById(Set.of(leader.getId(), recipient.getId(), outsider.getId()));
		}
	}
}
