package com.teamwork.backend.thread;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.config.websocket.StompDestinations;
import com.teamwork.backend.config.websocket.StompSubscribeTracker;
import com.teamwork.backend.config.websocket.StompTestClient;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.task.Task;
import com.teamwork.backend.task.TaskRepository;
import com.teamwork.backend.thread.dto.SendThreadMessageRequest;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.converter.StringMessageConverter;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Kiểm thử tích hợp luồng phát phản hồi thread qua STOMP sau khi commit giao dịch (issue #24).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, StompSubscribeTracker.Config.class })
class ThreadMessageRealtimeTests {

	private static final String ALLOWED_ORIGIN = "http://localhost:3000";
	private static final long TIMEOUT_MS = StompTestClient.DEFAULT_TIMEOUT.toMillis();

	@LocalServerPort
	private int port;

	@Autowired private JwtTokenService tokenService;
	@Autowired private JsonMapper jsonMapper;
	@Autowired private WorkGroupRepository workGroupRepository;
	@Autowired private GroupMemberRepository groupMemberRepository;
	@Autowired private UserRepository userRepository;
	@Autowired private TaskRepository taskRepository;
	@Autowired private ThreadMessageRepository threadMessageRepository;
	@Autowired private ThreadMessageService threadMessageService;
	@Autowired private TransactionTemplate transactionTemplate;
	@Autowired private JdbcTemplate jdbcTemplate;
	@Autowired private StompSubscribeTracker subscribeTracker;

	@MockitoSpyBean
	private SimpMessagingTemplate messagingTemplate;

	private RestClient restClient;
	private StompTestClient stompClient;
	private final List<WebSocketStompClient> extraClients = new ArrayList<>();
	private final List<ThreadPoolTaskScheduler> extraSchedulers = new ArrayList<>();

	private WorkGroup groupA;
	private WorkGroup groupB;
	private User leaderA;
	private User memberA;
	private User memberB;
	private User outsider;
	private Long resourceA;
	private Long taskA;
	private Long taskB;

	@BeforeEach
	void setUp() {
		this.subscribeTracker.clear();
		this.restClient = RestClient.builder().baseUrl("http://localhost:" + this.port).build();
		this.stompClient = new StompTestClient(this.port, ALLOWED_ORIGIN);

		this.groupA = this.workGroupRepository.save(new WorkGroup("Nhóm Thread RT A", null));
		this.groupB = this.workGroupRepository.save(new WorkGroup("Nhóm Thread RT B", null));
		this.leaderA = this.userRepository.save(new User("Trưởng nhóm A", "trt-leader-a@example.com", "test"));
		this.memberA = this.userRepository.save(new User("Thành viên A", "trt-member-a@example.com", "test"));
		this.memberB = this.userRepository.save(new User("Thành viên B", "trt-member-b@example.com", "test"));
		this.outsider = this.userRepository.save(new User("Người ngoài", "trt-outsider@example.com", "test"));

		this.groupMemberRepository.save(new GroupMember(this.groupA, this.leaderA, GroupRole.LEADER));
		this.groupMemberRepository.save(new GroupMember(this.groupA, this.memberA, GroupRole.MEMBER));
		this.groupMemberRepository.save(new GroupMember(this.groupB, this.memberB, GroupRole.LEADER));

		this.resourceA = this.jdbcTemplate.queryForObject("""
				INSERT INTO resources (group_id, uploader_id, file_name, content_type, size_bytes, storage_key)
				VALUES (?, ?, 'rt-doc.pdf', 'application/pdf', 128, ?)
				RETURNING id
				""", Long.class, this.groupA.getId(), this.leaderA.getId(), "rt/" + UUID.randomUUID());
		this.taskA = this.taskRepository.save(new Task(this.groupA.getId(), "Task A", null,
				LocalDate.of(2026, 12, 25), this.memberA.getId(), this.leaderA.getId(), Instant.now()))
			.getId();
		this.taskB = this.taskRepository.save(new Task(this.groupB.getId(), "Task B", null,
				LocalDate.of(2026, 12, 25), this.memberB.getId(), this.memberB.getId(), Instant.now()))
			.getId();
	}

	@AfterEach
	void tearDown() {
		this.stompClient.close();
		for (WebSocketStompClient client : this.extraClients) {
			client.stop();
		}
		this.extraClients.clear();
		for (ThreadPoolTaskScheduler scheduler : this.extraSchedulers) {
			scheduler.destroy();
		}
		this.extraSchedulers.clear();
		this.threadMessageRepository.deleteAllInBatch();
		this.jdbcTemplate.update("DELETE FROM resources");
		this.taskRepository.deleteAllInBatch();
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	@ParameterizedTest
	@EnumSource(ThreadTargetType.class)
	void memberPostBroadcastsExactlyOneMessageMatchingRestJsonToSubscribersIncludingSender(
			ThreadTargetType targetType) throws Exception {
		Long targetId = targetType == ThreadTargetType.RESOURCE ? this.resourceA : this.taskA;
		String topicA = StompDestinations.groupThreadMessages(this.groupA.getId());
		StompSession sessionA = this.stompClient.connect(tokenOf(this.leaderA));
		StompSession sessionB = this.stompClient.connect(tokenOf(this.memberA));
		BlockingQueue<String> queueA = subscribeAndWait(sessionA, topicA);
		BlockingQueue<String> queueB = subscribeAndWait(sessionB, topicA);

		ResponseEntity<String> postResponse = postThreadMessage(this.groupA.getId(), this.memberA,
				targetType, targetId, "Phản hồi realtime " + targetType.name());
		assertThat(postResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);

		String rawFrameA = queueA.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS);
		String rawFrameB = queueB.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS);
		assertThat(rawFrameA).isNotNull();
		assertThat(rawFrameB).isNotNull();

		JsonNode postJson = this.jsonMapper.readTree(postResponse.getBody());
		JsonNode frameJsonA = this.jsonMapper.readTree(rawFrameA);
		JsonNode frameJsonB = this.jsonMapper.readTree(rawFrameB);

		assertThat(frameJsonA.get("targetType").asText()).isEqualTo(targetType.name());
		assertThat(frameJsonA.get("targetId").asLong()).isEqualTo(targetId);
		assertThat(frameJsonA).isEqualTo(postJson);
		assertThat(frameJsonB).isEqualTo(postJson);
		assertThat(queueA.poll(200, TimeUnit.MILLISECONDS)).isNull();
		assertThat(queueB.poll(200, TimeUnit.MILLISECONDS)).isNull();
	}

	@Test
	void outsiderAndWildcardSubscribeAndClientSendAreRejected() throws Exception {
		assertSubscribeRejected(this.outsider, StompDestinations.groupThreadMessages(this.groupA.getId()),
				CommonErrorCode.NOT_FOUND.name());

		for (String wildcard : new String[] {
				"/topic/groups/*/thread-messages",
				"/topic/groups/+/thread-messages",
				"/topic/groups/" + this.groupA.getId() + "/*"
		}) {
			assertSubscribeRejected(this.leaderA, wildcard, CommonErrorCode.NOT_FOUND.name());
		}

		assertSendRejected(this.leaderA, StompDestinations.groupThreadMessages(this.groupA.getId()));
	}

	@Test
	void isolatesGroupsIgnoresFailedPostsAndStopsRemovedMember() throws Exception {
		String topicA = StompDestinations.groupThreadMessages(this.groupA.getId());
		StompSession leaderSession = this.stompClient.connect(tokenOf(this.leaderA));
		StompSession memberSession = this.stompClient.connect(tokenOf(this.memberA));
		BlockingQueue<String> leaderQueue = subscribeAndWait(leaderSession, topicA);
		BlockingQueue<String> memberQueue = subscribeAndWait(memberSession, topicA);
		BlockingQueue<String> memberControlQueue = subscribeAndWait(memberSession, "/user/queue/notifications");

		// Nhóm B gửi -> nhóm A không nhận
		ResponseEntity<String> groupBRes = postThreadMessage(this.groupB.getId(), this.memberB,
				ThreadTargetType.TASK, this.taskB, "Tin nhóm B");
		assertThat(groupBRes.getStatusCode()).isEqualTo(HttpStatus.CREATED);

		// POST lỗi -> không phát
		ResponseEntity<String> badRes = postThreadMessage(this.groupA.getId(), this.memberA,
				ThreadTargetType.RESOURCE, this.resourceA, "   ");
		assertThat(badRes.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

		// Loại memberA khỏi nhóm
		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.groupA.getId(), this.memberA.getId());

		// Tin đối chứng -> chỉ leader nhận, memberA bị loại không nhận
		ResponseEntity<String> controlRes = postThreadMessage(this.groupA.getId(), this.leaderA,
				ThreadTargetType.RESOURCE, this.resourceA, "Tin sau khi loại");
		assertThat(controlRes.getStatusCode()).isEqualTo(HttpStatus.CREATED);

		// Khung đối chứng gửi riêng cho thành viên bị loại để chắc chắn luồng outbound đã xử lý xong khung trước đó.
		this.messagingTemplate.convertAndSendToUser(String.valueOf(this.memberA.getId()), "/queue/notifications",
				"doi-chung-loai");

		String leaderFrame = leaderQueue.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS);
		assertThat(leaderFrame).isNotNull();
		assertThat(this.jsonMapper.readTree(leaderFrame))
			.isEqualTo(this.jsonMapper.readTree(controlRes.getBody()));
		assertThat(memberControlQueue.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isEqualTo("doi-chung-loai");
		assertThat(memberQueue).isEmpty();
	}

	@Test
	void brokerFailureDoesNotFailPostAndRollbackDoesNotBroadcast() throws Exception {
		String topicA = StompDestinations.groupThreadMessages(this.groupA.getId());
		StompSession leaderSession = this.stompClient.connect(tokenOf(this.leaderA));
		BlockingQueue<String> leaderQueue = subscribeAndWait(leaderSession, topicA);

		// Rollback -> không phát; gửi tin đối chứng ngay sau đó phải là khung đầu tiên nhận được
		this.transactionTemplate.executeWithoutResult(status -> {
			this.threadMessageService.send(this.groupA.getId(), this.leaderA.getId(),
					new SendThreadMessageRequest(ThreadTargetType.RESOURCE, this.resourceA, "Sẽ rollback"));
			status.setRollbackOnly();
		});

		ResponseEntity<String> controlRes = postThreadMessage(this.groupA.getId(), this.leaderA,
				ThreadTargetType.RESOURCE, this.resourceA, "Tin đối chứng sau rollback");
		assertThat(controlRes.getStatusCode()).isEqualTo(HttpStatus.CREATED);

		String firstFrame = leaderQueue.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS);
		assertThat(firstFrame).isNotNull();
		assertThat(this.jsonMapper.readTree(firstFrame))
			.isEqualTo(this.jsonMapper.readTree(controlRes.getBody()));
		assertThat(this.threadMessageRepository.count()).isEqualTo(1);

		// Broker lỗi -> POST vẫn trả 201 và lưu DB
		doThrow(new MessageDeliveryException("Broker down"))
			.when(this.messagingTemplate)
			.convertAndSend(anyString(), any(Object.class));

		ResponseEntity<String> postRes = postThreadMessage(this.groupA.getId(), this.leaderA,
				ThreadTargetType.RESOURCE, this.resourceA, "Broker lỗi vẫn 201");
		assertThat(postRes.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(this.threadMessageRepository.count()).isEqualTo(2);
	}

	private void assertSubscribeRejected(User actor, String destination, String expectedCode) throws Exception {
		BlockingQueue<String> errorCodes = new LinkedBlockingQueue<>();
		StompSession session = connectWithErrorQueue(actor, errorCodes);
		try {
			this.stompClient.subscribe(session, destination);
			assertThat(errorCodes.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isEqualTo(expectedCode);
		}
		finally {
			disconnectQuietly(session);
		}
	}

	private void assertSendRejected(User actor, String destination) throws Exception {
		BlockingQueue<String> errorCodes = new LinkedBlockingQueue<>();
		StompSession session = connectWithErrorQueue(actor, errorCodes);
		try {
			session.send(destination, "hello");
			assertThat(errorCodes.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS))
				.isEqualTo(CommonErrorCode.BAD_REQUEST.name());
		}
		finally {
			disconnectQuietly(session);
		}
	}

	private static void disconnectQuietly(StompSession session) {
		try {
			if (session.isConnected()) {
				session.disconnect();
			}
		}
		catch (RuntimeException ex) {
			// Phiên có thể đã bị server đóng sau khung ERROR.
		}
	}

	private StompSession connectWithErrorQueue(User actor, BlockingQueue<String> errorCodes) throws Exception {
		ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
		scheduler.setPoolSize(1);
		scheduler.initialize();
		this.extraSchedulers.add(scheduler);
		WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
		client.setMessageConverter(new StringMessageConverter(StandardCharsets.UTF_8));
		client.setTaskScheduler(scheduler);
		this.extraClients.add(client);

		StompHeaders connectHeaders = new StompHeaders();
		connectHeaders.add("Authorization", "Bearer " + tokenOf(actor));
		WebSocketHttpHeaders httpHeaders = new WebSocketHttpHeaders();
		httpHeaders.setOrigin(ALLOWED_ORIGIN);

		BlockingQueue<StompHeaders> connected = new LinkedBlockingQueue<>();
		StompSession session = client.connectAsync("ws://localhost:" + this.port + "/ws", httpHeaders, connectHeaders,
				new StompSessionHandlerAdapter() {
					@Override
					public void afterConnected(StompSession s, StompHeaders headers) {
						connected.add(headers);
					}

					@Override
					public void handleFrame(StompHeaders headers, Object payload) {
						if (headers.getFirst("message") != null) {
							errorCodes.add(headers.getFirst("message"));
						}
					}

					@Override
					public void handleException(StompSession s, StompCommand command, StompHeaders headers,
							byte[] payload, Throwable exception) {
						if (headers != null && headers.getFirst("message") != null) {
							errorCodes.add(headers.getFirst("message"));
						}
					}
				})
			.get(StompTestClient.DEFAULT_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
		assertThat(connected.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isNotNull();
		return session;
	}

	private BlockingQueue<String> subscribeAndWait(StompSession session, String destination) throws Exception {
		BlockingQueue<String> queue = this.stompClient.subscribe(session, destination);
		assertThat(this.subscribeTracker.awaitNext(StompTestClient.DEFAULT_TIMEOUT)).isEqualTo(destination);
		return queue;
	}

	private ResponseEntity<String> postThreadMessage(Long groupId, User actor, ThreadTargetType targetType,
			Long targetId, String content) {
		String json = this.jsonMapper.writeValueAsString(Map.of(
				"targetType", targetType.name(),
				"targetId", targetId,
				"content", content));
		return this.restClient.post()
			.uri("/api/groups/{groupId}/thread-messages", groupId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenOf(actor))
			.contentType(MediaType.APPLICATION_JSON)
			.body(json)
			.retrieve()
			.onStatus(HttpStatusCode::isError, (req, res) -> {})
			.toEntity(String.class);
	}

	private String tokenOf(User user) {
		return this.tokenService.issueAccessToken(user).getTokenValue();
	}

}
