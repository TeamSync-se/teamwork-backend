package com.teamwork.backend.notification.webpush;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.notification.Notification;
import com.teamwork.backend.notification.NotificationCreatedEvent;
import com.teamwork.backend.notification.NotificationRepository;
import com.teamwork.backend.notification.NotificationTargetType;
import com.teamwork.backend.notification.NotificationType;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "app.notifications.deadline-scan-delay=PT24H")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@Import(TestcontainersConfiguration.class)
class WebPushIntegrationTests {

	private static final String BASE = "/api/web-push";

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
	private JwtTokenService jwt;

	@Autowired
	private NotificationRepository notifications;

	@Autowired
	private ApplicationEventPublisher events;

	@Autowired
	private TransactionTemplate transactions;

	@Autowired
	private Clock clock;

	@MockitoSpyBean
	private WebPushEndpointPolicy endpoints;

	@MockitoBean
	private WebPushSender sender;

	@MockitoSpyBean
	private SimpMessagingTemplate stomp;

	@MockitoBean(name = WebPushConfiguration.EXECUTOR)
	private ThreadPoolTaskExecutor executor;

	private final Queue<Runnable> pending = new ArrayDeque<>();

	private User owner;

	private User other;

	private WorkGroup group;

	private String endpoint;

	@DynamicPropertySource
	static void enableWebPush(DynamicPropertyRegistry config) {
		config.add("WEB_PUSH_ENABLED", () -> "true");
		config.add("WEB_PUSH_VAPID_PUBLIC_KEY", () -> WebPushTestKeys.PUBLIC);
		config.add("WEB_PUSH_VAPID_PRIVATE_KEY", () -> WebPushTestKeys.PRIVATE);
		config.add("WEB_PUSH_VAPID_SUBJECT", () -> "mailto:push@example.test");
		config.add("WEB_PUSH_ALLOWED_HOSTS", () -> "fcm.googleapis.com,*.notify.windows.com,push.example.test");
	}

	@BeforeEach
	void setUp() throws UnknownHostException {
		String suffix = UUID.randomUUID().toString();
		this.owner = user("owner-" + suffix);
		this.other = user("other-" + suffix);
		this.group = this.groups.save(new WorkGroup("Nhóm kiểm thử Web Push", null));
		this.memberships.save(new GroupMember(this.group, this.owner, GroupRole.LEADER));
		this.memberships.save(new GroupMember(this.group, this.other, GroupRole.MEMBER));
		this.endpoint = "https://fcm.googleapis.com/wp/" + suffix;
		doReturn(new InetAddress[] { InetAddress.getByAddress(new byte[] { 8, 8, 8, 8 }) })
			.when(this.endpoints).resolve(anyString());
		doAnswer(invocation -> {
			this.pending.add(invocation.getArgument(0));
			return null;
		}).when(this.executor).execute(any(Runnable.class));
	}

	@Test
	void allApisRequireJwtAndReturnOnlyPublicConfiguration() throws Exception {
		this.mvc.perform(get(BASE + "/config")).andExpect(status().isUnauthorized());
		this.mvc.perform(post(BASE + "/subscriptions").contentType(MediaType.APPLICATION_JSON).content("{"))
			.andExpect(status().isUnauthorized());
		this.mvc.perform(delete(BASE + "/subscriptions/not-an-id")).andExpect(status().isUnauthorized());
		this.mvc.perform(get(BASE + "/config").header(AUTHORIZATION, bearer(this.owner)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true))
			.andExpect(jsonPath("$.publicKey").value(WebPushTestKeys.PUBLIC))
			.andExpect(jsonPath("$.*", hasSize(2)));
	}

	@Test
	void registersUpdatesAndDeletesOnlyOwnedDevices() throws Exception {
		long id = id(register(this.owner, body(this.endpoint, WebPushTestKeys.AUTH, "null"), 201));
		String normalized = this.endpoint.replace("fcm.googleapis.com", "FCM.googleapis.com:443");
		assertThat(id(register(this.owner, body(normalized, WebPushTestKeys.AUTH, "null"), 200))).isEqualTo(id);
		assertThat(version(id)).isEqualTo(1);
		Instant tomorrow = this.clock.instant().plusSeconds(86_400);
		assertThat(id(register(this.owner, body(normalized, WebPushTestKeys.OTHER_AUTH,
				Long.toString(tomorrow.toEpochMilli())), 200))).isEqualTo(id);
		assertThat(version(id)).isEqualTo(2);
		MvcResult conflict = register(this.other, body(this.endpoint, WebPushTestKeys.AUTH, "null"), 409);
		assertThat(conflict.getResponse().getContentAsString())
			.contains("PUSH_SUBSCRIPTION_CONFLICT").doesNotContain(this.endpoint, WebPushTestKeys.AUTH);

		long second = id(register(this.owner, body(this.endpoint + "/device2", WebPushTestKeys.AUTH, "null"), 201));
		String foreign = remove(this.other, Long.toString(id), 404).getResponse().getContentAsString();
		remove(this.owner, Long.toString(id), 204);
		String missing = remove(this.owner, Long.toString(id), 404).getResponse().getContentAsString();
		assertThat(this.json.readTree(foreign).path("detail")).isEqualTo(this.json.readTree(missing).path("detail"));
		remove(this.owner, "invalid", 400);
		assertThat(exists(second)).isTrue();
		assertThat(this.pending).isEmpty();
	}

	@Test
	void validatesJsonTypesAndFieldsWithoutEchoingSensitiveValues() throws Exception {
		assertThat(register(this.owner, "{", 400).getResponse().getContentAsString()).contains("BAD_REQUEST");
		for (String invalid : List.of("\"12\"", "12.5", "1e12", "true")) {
			assertThat(register(this.owner, body(this.endpoint, WebPushTestKeys.AUTH, invalid), 400)
				.getResponse().getContentAsString()).contains("BAD_REQUEST").doesNotContain(this.endpoint);
		}
		assertThat(register(this.owner, body(this.endpoint, WebPushTestKeys.AUTH, "9007199254740992"), 400)
			.getResponse().getContentAsString()).contains("VALIDATION_ERROR", "expirationTime");
		assertThat(register(this.owner, body(this.endpoint, WebPushTestKeys.AUTH, "1"), 400)
			.getResponse().getContentAsString()).contains("VALIDATION_ERROR", "expirationTime");
		assertThat(register(this.owner, """
				{"endpoint":"https://fcm.googleapis.com/private-marker","keys":{"p256dh":"invalid-key","auth":"invalid-auth"}}
				""", 400).getResponse().getContentAsString()).contains("keys.p256dh", "keys.auth")
			.doesNotContain("private-marker", "invalid-key", "invalid-auth");
		assertThat(register(this.owner, "{\"endpoint\":42}", 400).getResponse().getContentAsString())
			.contains("BAD_REQUEST");
		assertThat(this.pending).isEmpty();
		verifyNoInteractions(this.sender);
	}

	@Test
	void rejectsNonPublicResolutionBeforeStoring() throws Exception {
		org.mockito.Mockito.doThrow(new UnknownHostException("private test address"))
			.when(this.endpoints).resolve("fcm.googleapis.com");
		assertThat(register(this.owner, body(this.endpoint, WebPushTestKeys.AUTH, "null"), 400)
			.getResponse().getContentAsString()).contains("endpoint").doesNotContain("private test address");
		assertThat(rows(this.endpoint)).isZero();
		verifyNoInteractions(this.sender);
	}

	@Test
	void concurrentRegistrationsDeduplicateAndPreserveOwnership() throws Exception {
		for (boolean sameAccount : List.of(true, false)) {
			String shared = this.endpoint + "/race/" + sameAccount;
			CountDownLatch gate = new CountDownLatch(1);
			try (var threadPool = Executors.newVirtualThreadPerTaskExecutor()) {
				var first = threadPool.submit(() -> concurrentRegistration(gate, this.owner, shared));
				var second = threadPool.submit(() -> concurrentRegistration(gate,
						sameAccount ? this.owner : this.other, shared));
				gate.countDown();
				MvcResult a = first.get(10, TimeUnit.SECONDS);
				MvcResult b = second.get(10, TimeUnit.SECONDS);
				assertThat(List.of(a.getResponse().getStatus(), b.getResponse().getStatus()))
					.containsExactlyInAnyOrder(201, sameAccount ? 200 : 409);
				assertThat(rows(shared)).isEqualTo(1);
				if (sameAccount) {
					assertThat(id(a)).isEqualTo(id(b));
				}
				else {
					long winner = a.getResponse().getStatus() == 201 ? this.owner.getId() : this.other.getId();
					assertThat(this.jdbc.queryForObject("SELECT user_id FROM web_push_subscriptions WHERE endpoint_key = ?",
							Long.class, shared)).isEqualTo(winner);
				}
			}
		}
	}

	@Test
	void onlyCommittedNotificationsQueueAndAllFiveTypesUseTheSavedPayload() throws Exception {
		commitNotification();
		assertThat(this.pending).isEmpty();
		register(this.owner, body(this.endpoint, WebPushTestKeys.AUTH, "null"), 201);
		register(this.other, body(this.endpoint + "/other", WebPushTestKeys.AUTH, "null"), 201);
		this.transactions.executeWithoutResult(status -> {
			publish(NotificationType.TASK_ASSIGNED);
			assertThat(this.pending).isEmpty();
			status.setRollbackOnly();
		});
		assertThat(this.pending).isEmpty();
		verifyNoInteractions(this.sender);
		when(this.sender.send(any(), any(), any())).thenReturn(201);
		List<Notification> committed = new ArrayList<>();
		this.transactions.executeWithoutResult(status -> {
			for (NotificationType type : NotificationType.values()) {
				committed.add(publish(type));
			}
			assertThat(this.pending).isEmpty();
		});
		assertThat(this.pending).hasSize(5);
		drain();
		for (Notification saved : committed) {
			verify(this.sender).send(any(), eq(new WebPushSubscriptionRepository.Delivery(this.endpoint,
					WebPushTestKeys.BROWSER_PUBLIC, WebPushTestKeys.AUTH)), eq(WebPushMessage.of(saved)));
			verify(this.stomp).convertAndSendToUser(this.owner.getId().toString(), "/queue/notifications", saved.toResponse());
			var payload = this.json.readTree(this.json.writeValueAsBytes(WebPushMessage.of(saved)));
			assertThat(payload.size()).isEqualTo(7);
			assertThat(payload.path("createdAt").asString()).isEqualTo(saved.createdAt().toString());
			assertThat(this.jdbc.queryForObject("SELECT is_read FROM notifications WHERE id = ?",
					Boolean.class, saved.id())).isFalse();
		}
	}

	@Test
	void jobsSkipRemovedExpiredUpdatedAndNoLongerAuthorizedSubscriptions() throws Exception {
		long id = id(register(this.owner, body(this.endpoint, WebPushTestKeys.AUTH, "null"), 201));
		commitNotification();
		register(this.owner, body(this.endpoint, WebPushTestKeys.OTHER_AUTH, "null"), 200);
		drain();
		commitNotification();
		this.jdbc.update("UPDATE web_push_subscriptions SET expiration_time = now() - interval '1 second' WHERE id = ?", id);
		drain();
		assertThat(exists(id)).isTrue();
		register(this.owner, body(this.endpoint, WebPushTestKeys.AUTH, "null"), 200);
		commitNotification();
		remove(this.owner, Long.toString(id), 204);
		long replacement = id(register(this.owner, body(this.endpoint, WebPushTestKeys.AUTH, "null"), 201));
		assertThat(replacement).isNotEqualTo(id);
		drain();
		commitNotification();
		this.jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.group.getId(), this.owner.getId());
		drain();
		verifyNoInteractions(this.sender);
		assertThat(exists(replacement)).isTrue();
	}

	@Test
	void obsoleteResponseCannotDeleteAConcurrentUpdate() throws Exception {
		long id = id(register(this.owner, body(this.endpoint, WebPushTestKeys.AUTH, "null"), 201));
		commitNotification();
		when(this.sender.send(any(), any(), any())).thenAnswer(call -> {
			register(this.owner, body(this.endpoint, WebPushTestKeys.OTHER_AUTH, "null"), 200);
			return 410;
		});
		drain();
		assertThat(exists(id)).isTrue();
		assertThat(version(id)).isEqualTo(2);
	}

	@Test
	void obsoleteResponseCannotDeleteSubscriptionRecreatedAfterCancellation() throws Exception {
		long original = id(register(this.owner, body(this.endpoint, WebPushTestKeys.AUTH, "null"), 201));
		commitNotification();
		when(this.sender.send(any(), any(), any())).thenAnswer(call -> {
			remove(this.owner, Long.toString(original), 204);
			long restored = id(register(this.owner, body(this.endpoint, WebPushTestKeys.AUTH, "null"), 201));
			assertThat(restored).isNotEqualTo(original);
			return 410;
		});
		drain();
		assertThat(exists(original)).isFalse();
		assertThat(rows(this.endpoint)).isEqualTo(1);
		verify(this.sender).send(any(), any(), any());
	}

	@ParameterizedTest
	@CsvSource({
		"fcm.googleapis.com,404,false", "fcm.googleapis.com,410,false", "fcm.googleapis.com,429,true",
		"fcm.googleapis.com,503,true", "fcm.googleapis.com,403,true", "wns1.notify.windows.com,404,false",
		"wns1.notify.windows.com,410,true", "push.example.test,404,true"
	})
	void disposesOnlyStatusesDefinedForEachProvider(String hostname, int response, boolean remains) throws Exception {
		String target = this.endpoint.replace("fcm.googleapis.com", hostname);
		long id = id(register(this.owner, body(target, WebPushTestKeys.AUTH, "null"), 201));
		when(this.sender.send(any(), any(), any())).thenReturn(response);
		commitNotification();
		drain();
		assertThat(exists(id)).isEqualTo(remains);
		assertThat(mockingDetails(this.sender).getInvocations()).hasSize(1);
	}

	@Test
	void timeoutAndFullQueueDoNotInterfereWithOtherDevicesOrWithRestAndStomp(CapturedOutput output) throws Exception {
		long first = id(register(this.owner, body(this.endpoint, WebPushTestKeys.AUTH, "null"), 201));
		long second = id(register(this.owner, body(this.endpoint + "/other", WebPushTestKeys.AUTH, "null"), 201));
		when(this.sender.send(any(), any(), any()))
			.thenThrow(new java.util.concurrent.TimeoutException(this.endpoint + " " + WebPushTestKeys.AUTH))
			.thenReturn(201);
		doAnswer(call -> { this.pending.add(call.getArgument(0)); return null; })
			.doAnswer(call -> { this.pending.add(call.getArgument(0)); return null; })
			.doThrow(new TaskRejectedException("full test queue"))
			.when(this.executor).execute(any(Runnable.class));

		var sent = commitNotification();
		assertThat(this.pending).hasSize(2);
		drain();
		var dropped = commitNotification();
		assertThat(this.pending).isEmpty();
		assertThat(mockingDetails(this.sender).getInvocations()).hasSize(2);
		assertThat(exists(first)).isTrue();
		assertThat(exists(second)).isTrue();
		assertThat(output.getAll()).doesNotContain(this.endpoint, WebPushTestKeys.AUTH);
		verify(this.stomp).convertAndSendToUser(this.owner.getId().toString(), "/queue/notifications", sent.toResponse());
		verify(this.stomp).convertAndSendToUser(this.owner.getId().toString(), "/queue/notifications", dropped.toResponse());
		this.mvc.perform(get("/api/notifications").header(AUTHORIZATION, bearer(this.owner)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(2)));
		this.mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
				"/api/notifications/{id}/read", sent.id()).header(AUTHORIZATION, bearer(this.owner)))
			.andExpect(status().isOk());
		assertThat(this.pending).isEmpty();
	}

	private User user(String email) {
		return this.users.save(new User("Tài khoản Web Push", email + "@example.test", "test-hash"));
	}

	private String bearer(User user) {
		return "Bearer " + this.jwt.issueAccessToken(user).getTokenValue();
	}

	private static String body(String endpoint, String auth, String expiry) {
		return """
				{"endpoint":"%s","keys":{"p256dh":"%s","auth":"%s"},"expirationTime":%s}
				""".formatted(endpoint, WebPushTestKeys.BROWSER_PUBLIC, auth, expiry);
	}

	private MvcResult register(User user, String body, int statusCode) throws Exception {
		return this.mvc.perform(post(BASE + "/subscriptions").header(AUTHORIZATION, bearer(user))
				.contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().is(statusCode))
			.andExpect(content().contentType(statusCode >= 400 ? MediaType.APPLICATION_PROBLEM_JSON : MediaType.APPLICATION_JSON))
			.andReturn();
	}

	private MvcResult concurrentRegistration(CountDownLatch gate, User user, String target) throws Exception {
		assertThat(gate.await(5, TimeUnit.SECONDS)).isTrue();
		return this.mvc.perform(post(BASE + "/subscriptions").header(AUTHORIZATION, bearer(user))
				.contentType(MediaType.APPLICATION_JSON).content(body(target, WebPushTestKeys.AUTH, "null"))).andReturn();
	}

	private MvcResult remove(User user, String id, int statusCode) throws Exception {
		return this.mvc.perform(delete(BASE + "/subscriptions/{id}", id).header(AUTHORIZATION, bearer(user)))
			.andExpect(status().is(statusCode)).andReturn();
	}

	private long id(MvcResult result) throws Exception {
		var response = this.json.readTree(result.getResponse().getContentAsString());
		assertThat(response.size()).isEqualTo(1);
		return response.path("id").asLong();
	}

	private long version(long id) {
		return this.jdbc.queryForObject("SELECT version FROM web_push_subscriptions WHERE id = ?", Long.class, id);
	}

	private long rows(String target) {
		return this.jdbc.queryForObject("SELECT count(*) FROM web_push_subscriptions WHERE endpoint_key = ?",
				Long.class, target);
	}

	private boolean exists(long id) {
		return this.jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM web_push_subscriptions WHERE id = ?)",
				Boolean.class, id);
	}

	private Notification commitNotification() {
		return this.transactions.execute(status -> publish(NotificationType.TASK_UPDATED));
	}

	private Notification publish(NotificationType type) {
		NotificationTargetType target = type.name().startsWith("TASK") ? NotificationTargetType.TASK : NotificationTargetType.MEETING;
		Notification saved = this.notifications.insert(this.owner.getId(), this.group.getId(), type, target, 1L,
				"Nội dung Web Push kiểm thử " + type, this.clock.instant()).orElseThrow();
		this.events.publishEvent(new NotificationCreatedEvent(saved));
		return saved;
	}

	private void drain() {
		while (!this.pending.isEmpty()) {
			this.pending.remove().run();
		}
	}

}
