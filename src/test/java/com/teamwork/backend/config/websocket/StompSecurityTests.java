package com.teamwork.backend.config.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.converter.StringMessageConverter;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * Kiểm thử tích hợp hạ tầng WebSocket/STOMP (issue #17): bắt tay Origin, xác thực {@code CONNECT},
 * kiểm tra quyền và danh sách trắng ở {@code SUBSCRIBE}, chặn {@code SEND}, và kiểm tra lại thành viên ở
 * {@code clientOutboundChannel}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, StompSecurityTests.SubscribeTrackerConfig.class })
class StompSecurityTests {

	private static final String ALLOWED_ORIGIN = "http://localhost:3000";

	private static final Duration TIMEOUT = Duration.ofSeconds(5);

	@LocalServerPort
	private int port;

	@Autowired
	private JwtTokenService tokenService;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Autowired
	private SimpMessagingTemplate messagingTemplate;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private SubscribeTracker subscribeTracker;

	private WorkGroup groupA;

	private WorkGroup groupB;

	private User leaderA;

	private User memberA;

	private User outsider;

	private WebSocketStompClient stompClient;

	private ThreadPoolTaskScheduler clientScheduler;

	private final List<StompSession> openSessions = new ArrayList<>();

	@BeforeEach
	void setUp() {
		this.subscribeTracker.clear();
		this.groupA = this.workGroupRepository.save(new WorkGroup("Nhóm STOMP A", null));
		this.groupB = this.workGroupRepository.save(new WorkGroup("Nhóm STOMP B", null));
		this.leaderA = this.userRepository.save(new User("Trưởng nhóm A", "stomp-leader-a@example.com", "test"));
		this.memberA = this.userRepository.save(new User("Thành viên A", "stomp-member-a@example.com", "test"));
		this.outsider = this.userRepository.save(new User("Người ngoài", "stomp-outsider@example.com", "test"));
		this.groupMemberRepository.save(new GroupMember(this.groupA, this.leaderA, GroupRole.LEADER));
		this.groupMemberRepository.save(new GroupMember(this.groupA, this.memberA, GroupRole.MEMBER));

		this.clientScheduler = new ThreadPoolTaskScheduler();
		this.clientScheduler.setPoolSize(1);
		this.clientScheduler.setThreadNamePrefix("stomp-test-client-");
		this.clientScheduler.initialize();

		this.stompClient = new WebSocketStompClient(new StandardWebSocketClient());
		this.stompClient.setMessageConverter(new StringMessageConverter());
		this.stompClient.setTaskScheduler(this.clientScheduler);
		this.stompClient.setDefaultHeartbeat(new long[] { 10000L, 10000L });
	}

	@AfterEach
	void tearDown() {
		for (StompSession session : this.openSessions) {
			try {
				if (session.isConnected()) {
					session.disconnect();
				}
			}
			catch (RuntimeException ex) {
				// Server đã đóng phiên sau khung ERROR; không để lỗi này làm bỏ dở bước dọn dữ liệu bên dưới.
			}
		}
		this.openSessions.clear();
		this.clientScheduler.shutdown();
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	@Test
	void connectWithValidTokenSucceedsAndReturns10sHeartbeat() throws Exception {
		TestSessionClient client = connect(tokenOf(this.leaderA), ALLOWED_ORIGIN);
		assertThat(client.connectedHeaders.getHeartbeat()).containsExactly(10000L, 10000L);
	}

	@Test
	void connectWithoutOrWithInvalidOrExpiredTokenReturnsUnauthorizedError() throws Exception {
		assertConnectRejected(null);
		assertConnectRejected("khong-phai-jwt");

		Instant now = Instant.now();
		String expiredToken = this.jwtEncoder
			.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
					JwtClaimsSet.builder()
						.subject(String.valueOf(this.leaderA.getId()))
						.issuedAt(now.minus(Duration.ofDays(2)))
						.expiresAt(now.minusSeconds(10))
						.build()))
			.getTokenValue();
		assertConnectRejected(expiredToken);
	}

	@Test
	void handshakeFromUnknownOriginIsRejected() {
		StompHeaders connectHeaders = new StompHeaders();
		connectHeaders.add("Authorization", "Bearer " + tokenOf(this.leaderA));
		WebSocketHttpHeaders httpHeaders = new WebSocketHttpHeaders();
		httpHeaders.setOrigin("http://evil.example");

		TestSessionHandler handler = new TestSessionHandler();
		assertThatThrownBy(() -> this.stompClient
			.connectAsync(wsUrl(), httpHeaders, connectHeaders, handler)
			.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS))
			.isInstanceOf(ExecutionException.class);
	}

	@Test
	void subscribeRejectedWithSameNotFoundMessageForOutsiderMissingAndNonNumericGroup() throws Exception {
		ErrorFrame outsiderErr = subscribeAndExpectError(this.outsider, "/topic/groups/" + this.groupA.getId() + "/messages");
		ErrorFrame missingErr = subscribeAndExpectError(this.leaderA,
				"/topic/groups/" + (this.groupB.getId() + 9999) + "/messages");
		ErrorFrame nonNumericErr = subscribeAndExpectError(this.leaderA, "/topic/groups/abc/messages");

		assertThat(outsiderErr.code()).isEqualTo("NOT_FOUND");
		assertThat(missingErr.code()).isEqualTo("NOT_FOUND");
		assertThat(nonNumericErr.code()).isEqualTo("NOT_FOUND");
		assertThat(outsiderErr.body()).isEqualTo(GroupAccessService.GROUP_NOT_FOUND_MESSAGE);
		assertThat(missingErr.body()).isEqualTo(outsiderErr.body());
		assertThat(nonNumericErr.body()).isEqualTo(outsiderErr.body());
	}

	@Test
	void subscribeWildcardAndOutOfContractDestinationsAreRejected() throws Exception {
		List<String> invalidDestinations = List.of("/topic/groups/*/messages", "/topic/groups/{id}/messages",
				"/topic/**", "/topic/groups", "/queue/abc");
		for (String destination : invalidDestinations) {
			ErrorFrame error = subscribeAndExpectError(this.leaderA, destination);
			assertThat(error.code()).as("destination %s", destination).isEqualTo("NOT_FOUND");
		}
	}

	@Test
	void subscribeUserQueueSucceedsAndReceivesUserTargetedMessage() throws Exception {
		TestSessionClient client = connect(tokenOf(this.memberA), ALLOWED_ORIGIN);
		BlockingQueue<String> received = subscribeAndWait(client.session, "/user/queue/notifications");

		this.messagingTemplate.convertAndSendToUser(String.valueOf(this.memberA.getId()), "/queue/notifications",
				"thong-bao-rieng");

		assertThat(received.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)).isEqualTo("thong-bao-rieng");
	}

	@Test
	void memberSubscribingOwnGroupReceivesBroadcast() throws Exception {
		TestSessionClient client = connect(tokenOf(this.memberA), ALLOWED_ORIGIN);
		BlockingQueue<String> received = subscribeAndWait(client.session,
				"/topic/groups/" + this.groupA.getId() + "/messages");

		this.messagingTemplate.convertAndSend("/topic/groups/" + this.groupA.getId() + "/messages", "tin-nhom-a");

		assertThat(received.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)).isEqualTo("tin-nhom-a");
	}

	@Test
	void subscriberToGroupADoesNotReceiveMessagesSentToGroupB() throws Exception {
		TestSessionClient client = connect(tokenOf(this.leaderA), ALLOWED_ORIGIN);
		BlockingQueue<String> received = subscribeAndWait(client.session,
				"/topic/groups/" + this.groupA.getId() + "/messages");

		this.messagingTemplate.convertAndSend("/topic/groups/" + this.groupB.getId() + "/messages", "tin-nhom-b");
		this.messagingTemplate.convertAndSend("/topic/groups/" + this.groupA.getId() + "/messages", "doi-chung-a");

		assertThat(received.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)).isEqualTo("doi-chung-a");
	}

	@Test
	void sendFramesAreRejectedWithBadRequestAndNeverReachSubscribers() throws Exception {
		TestSessionClient listener = connect(tokenOf(this.leaderA), ALLOWED_ORIGIN);
		String groupTopic = "/topic/groups/" + this.groupA.getId() + "/messages";
		BlockingQueue<String> groupMessages = subscribeAndWait(listener.session, groupTopic);
		BlockingQueue<String> userMessages = subscribeAndWait(listener.session, "/user/queue/notifications");

		ErrorFrame groupSendErr = sendAndExpectError(this.memberA, groupTopic, "gia-mao-nhom");
		assertThat(groupSendErr.code()).isEqualTo("BAD_REQUEST");

		ErrorFrame userSendErr = sendAndExpectError(this.memberA,
				"/user/" + this.leaderA.getId() + "/queue/notifications", "gia-mao-user");
		assertThat(userSendErr.code()).isEqualTo("BAD_REQUEST");

		this.messagingTemplate.convertAndSend(groupTopic, "doi-chung-nhom");
		this.messagingTemplate.convertAndSendToUser(String.valueOf(this.leaderA.getId()), "/queue/notifications",
				"doi-chung-user");

		assertThat(groupMessages.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)).isEqualTo("doi-chung-nhom");
		assertThat(userMessages.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)).isEqualTo("doi-chung-user");
	}

	@Test
	void removedMemberStopsReceivingGroupMessagesImmediately() throws Exception {
		TestSessionClient clientA = connect(tokenOf(this.leaderA), ALLOWED_ORIGIN);
		TestSessionClient clientB = connect(tokenOf(this.memberA), ALLOWED_ORIGIN);
		String groupTopic = "/topic/groups/" + this.groupA.getId() + "/messages";

		BlockingQueue<String> messagesA = subscribeAndWait(clientA.session, groupTopic);
		BlockingQueue<String> messagesB = subscribeAndWait(clientB.session, groupTopic);
		BlockingQueue<String> controlB = subscribeAndWait(clientB.session, "/user/queue/notifications");

		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?", this.groupA.getId(),
				this.memberA.getId());

		this.messagingTemplate.convertAndSend(groupTopic, "tin-sau-khi-loai-b");
		this.messagingTemplate.convertAndSendToUser(String.valueOf(this.memberA.getId()), "/queue/notifications",
				"doi-chung-b");

		assertThat(messagesA.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)).isEqualTo("tin-sau-khi-loai-b");
		assertThat(controlB.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)).isEqualTo("doi-chung-b");
		assertThat(messagesB).isEmpty();
	}

	private void assertConnectRejected(String token) throws Exception {
		StompHeaders connectHeaders = new StompHeaders();
		if (token != null) {
			connectHeaders.add("Authorization", "Bearer " + token);
		}
		WebSocketHttpHeaders httpHeaders = new WebSocketHttpHeaders();
		httpHeaders.setOrigin(ALLOWED_ORIGIN);

		TestSessionHandler handler = new TestSessionHandler();
		try {
			this.stompClient.connectAsync(wsUrl(), httpHeaders, connectHeaders, handler)
				.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
		}
		catch (ExecutionException expected) {
			// Server đóng kết nối sau khung ERROR ở bước CONNECT.
		}
		ErrorFrame error = handler.errors.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
		assertThat(error).isNotNull();
		assertThat(error.code()).isEqualTo("UNAUTHORIZED");
	}

	private ErrorFrame subscribeAndExpectError(User actor, String destination) throws Exception {
		TestSessionClient client = connect(tokenOf(actor), ALLOWED_ORIGIN);
		subscribe(client.session, destination);
		ErrorFrame error = client.errors.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
		assertThat(error).as("Expected ERROR frame for destination %s", destination).isNotNull();
		return error;
	}

	private ErrorFrame sendAndExpectError(User actor, String destination, String payload) throws Exception {
		TestSessionClient client = connect(tokenOf(actor), ALLOWED_ORIGIN);
		client.session.send(destination, payload);
		ErrorFrame error = client.errors.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
		assertThat(error).as("Expected ERROR frame for SEND %s", destination).isNotNull();
		return error;
	}

	private TestSessionClient connect(String token, String origin) throws Exception {
		StompHeaders connectHeaders = new StompHeaders();
		connectHeaders.add("Authorization", "Bearer " + token);
		WebSocketHttpHeaders httpHeaders = new WebSocketHttpHeaders();
		httpHeaders.setOrigin(origin);

		TestSessionHandler handler = new TestSessionHandler();
		StompSession session = this.stompClient.connectAsync(wsUrl(), httpHeaders, connectHeaders, handler)
			.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
		this.openSessions.add(session);
		StompHeaders connectedHeaders = handler.connectedHeaders.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
		assertThat(connectedHeaders).isNotNull();
		return new TestSessionClient(session, connectedHeaders, handler.errors);
	}

	private BlockingQueue<String> subscribeAndWait(StompSession session, String destination) throws Exception {
		BlockingQueue<String> queue = subscribe(session, destination);
		String subscribed = this.subscribeTracker.awaitNext();
		assertThat(subscribed).isEqualTo(destination);
		return queue;
	}

	private static BlockingQueue<String> subscribe(StompSession session, String destination) {
		BlockingQueue<String> queue = new LinkedBlockingQueue<>();
		session.subscribe(destination, new StompFrameHandler() {
			@Override
			public Type getPayloadType(StompHeaders headers) {
				return String.class;
			}

			@Override
			public void handleFrame(StompHeaders headers, Object payload) {
				if (payload != null) {
					queue.add(payload.toString());
				}
			}
		});
		return queue;
	}

	private String tokenOf(User user) {
		return this.tokenService.issueAccessToken(user).getTokenValue();
	}

	private String wsUrl() {
		return "ws://localhost:" + this.port + "/ws";
	}

	private record ErrorFrame(String code, String body) {
	}

	private record TestSessionClient(StompSession session, StompHeaders connectedHeaders,
			BlockingQueue<ErrorFrame> errors) {
	}

	private static final class TestSessionHandler extends StompSessionHandlerAdapter {

		private final BlockingQueue<StompHeaders> connectedHeaders = new LinkedBlockingQueue<>();

		private final BlockingQueue<ErrorFrame> errors = new LinkedBlockingQueue<>();

		@Override
		public void afterConnected(StompSession session, StompHeaders connectedHeaders) {
			this.connectedHeaders.add(connectedHeaders);
		}

		@Override
		public Type getPayloadType(StompHeaders headers) {
			return String.class;
		}

		@Override
		public void handleFrame(StompHeaders headers, Object payload) {
			String code = (headers != null) ? headers.getFirst("message") : null;
			String body = (payload != null) ? payload.toString() : "";
			this.errors.add(new ErrorFrame(code, body));
		}

	}

	@TestConfiguration
	static class SubscribeTrackerConfig {

		@Component
		static class InnerSubscribeTracker extends SubscribeTracker {

		}

	}

	static class SubscribeTracker {

		private final BlockingQueue<String> destinations = new LinkedBlockingQueue<>();

		@EventListener
		public void onSubscribe(SessionSubscribeEvent event) {
			String destination = (String) event.getMessage().getHeaders().get("simpDestination");
			if (destination != null) {
				this.destinations.add(destination);
			}
		}

		String awaitNext() throws InterruptedException {
			return this.destinations.poll(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
		}

		void clear() {
			this.destinations.clear();
		}

	}

}
