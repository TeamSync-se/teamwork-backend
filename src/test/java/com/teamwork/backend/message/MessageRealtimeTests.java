package com.teamwork.backend.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.config.websocket.StompDestinations;
import com.teamwork.backend.config.websocket.StompTestClient;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.message.dto.SendMessageRequest;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.stereotype.Component;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Kiểm thử tích hợp luồng phát tin nhắn mới qua STOMP sau khi commit giao dịch (issue #17).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, MessageRealtimeTests.SubscribeTrackerConfig.class })
class MessageRealtimeTests {

	private static final String ALLOWED_ORIGIN = "http://localhost:3000";

	private static final long TIMEOUT_MS = StompTestClient.DEFAULT_TIMEOUT.toMillis();

	@LocalServerPort
	private int port;

	@Autowired
	private JwtTokenService tokenService;

	@Autowired
	private JsonMapper jsonMapper;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private MessageRepository messageRepository;

	@Autowired
	private MessageService messageService;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private SubscribeTracker subscribeTracker;

	@MockitoSpyBean
	private SimpMessagingTemplate messagingTemplate;

	private RestClient restClient;

	private StompTestClient stompClient;

	private WorkGroup groupA;

	private WorkGroup groupB;

	private User leaderA;

	private User memberA;

	private User memberB;

	private User outsider;

	@BeforeEach
	void setUp() {
		this.subscribeTracker.clear();
		this.restClient = RestClient.builder().baseUrl("http://localhost:" + this.port).build();
		this.stompClient = new StompTestClient(this.port, ALLOWED_ORIGIN);

		this.groupA = this.workGroupRepository.save(new WorkGroup("Nhóm Realtime A", null));
		this.groupB = this.workGroupRepository.save(new WorkGroup("Nhóm Realtime B", null));
		this.leaderA = this.userRepository.save(new User("Trưởng nhóm A", "rt-leader-a@example.com", "test"));
		this.memberA = this.userRepository.save(new User("Thành viên A", "rt-member-a@example.com", "test"));
		this.memberB = this.userRepository.save(new User("Thành viên B", "rt-member-b@example.com", "test"));
		this.outsider = this.userRepository.save(new User("Người ngoài", "rt-outsider@example.com", "test"));

		this.groupMemberRepository.save(new GroupMember(this.groupA, this.leaderA, GroupRole.LEADER));
		this.groupMemberRepository.save(new GroupMember(this.groupA, this.memberA, GroupRole.MEMBER));
		this.groupMemberRepository.save(new GroupMember(this.groupB, this.memberB, GroupRole.LEADER));
	}

	@AfterEach
	void tearDown() {
		this.stompClient.close();
		this.messageRepository.deleteAllInBatch();
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	@Test
	void memberPostBroadcastsExactlyOneMessageMatchingRestJsonToSubscribersIncludingSender() throws Exception {
		String topicA = StompDestinations.groupMessages(this.groupA.getId());
		StompSession sessionA = this.stompClient.connect(tokenOf(this.leaderA));
		StompSession sessionB = this.stompClient.connect(tokenOf(this.memberA));
		BlockingQueue<String> queueA = subscribeAndWait(sessionA, topicA);
		BlockingQueue<String> queueB = subscribeAndWait(sessionB, topicA);

		ResponseEntity<String> postResponse = postMessage(this.groupA.getId(), this.memberA, "Xin chào realtime!");
		assertThat(postResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);

		String rawFrameA = queueA.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS);
		String rawFrameB = queueB.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS);
		assertThat(rawFrameA).isNotNull();
		assertThat(rawFrameB).isNotNull();

		JsonNode postJson = this.jsonMapper.readTree(postResponse.getBody());
		JsonNode frameJsonA = this.jsonMapper.readTree(rawFrameA);
		JsonNode frameJsonB = this.jsonMapper.readTree(rawFrameB);

		assertThat(frameJsonA.get("createdAt").isString()).isTrue();
		assertThat(frameJsonA).isEqualTo(postJson);
		assertThat(frameJsonB).isEqualTo(postJson);
		assertThat(queueA.poll(200, TimeUnit.MILLISECONDS)).isNull();
		assertThat(queueB.poll(200, TimeUnit.MILLISECONDS)).isNull();
	}

	@Test
	void invalidOrOutsiderPostEmitsNothingVerifiedByControlMessage() throws Exception {
		String topicA = StompDestinations.groupMessages(this.groupA.getId());
		StompSession sessionA = this.stompClient.connect(tokenOf(this.leaderA));
		BlockingQueue<String> queueA = subscribeAndWait(sessionA, topicA);

		ResponseEntity<String> invalidRes = postRawMessage(this.groupA.getId(), this.memberA, "{\"content\":\"   \"}");
		assertThat(invalidRes.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

		ResponseEntity<String> outsiderRes = postMessage(this.groupA.getId(), this.outsider, "Người ngoài gửi");
		assertThat(outsiderRes.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

		ResponseEntity<String> controlRes = postMessage(this.groupA.getId(), this.memberA, "Tin đối chứng");
		assertThat(controlRes.getStatusCode()).isEqualTo(HttpStatus.CREATED);

		String firstFrame = queueA.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS);
		assertThat(firstFrame).isNotNull();
		assertThat(this.jsonMapper.readTree(firstFrame))
			.isEqualTo(this.jsonMapper.readTree(controlRes.getBody()));
	}

	@Test
	void postToGroupBDoesNotReachGroupASubscriber() throws Exception {
		String topicA = StompDestinations.groupMessages(this.groupA.getId());
		StompSession sessionA = this.stompClient.connect(tokenOf(this.leaderA));
		BlockingQueue<String> queueA = subscribeAndWait(sessionA, topicA);

		ResponseEntity<String> groupBRes = postMessage(this.groupB.getId(), this.memberB, "Tin của nhóm B");
		assertThat(groupBRes.getStatusCode()).isEqualTo(HttpStatus.CREATED);

		ResponseEntity<String> controlRes = postMessage(this.groupA.getId(), this.leaderA, "Tin đối chứng nhóm A");
		assertThat(controlRes.getStatusCode()).isEqualTo(HttpStatus.CREATED);

		String firstFrame = queueA.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS);
		assertThat(firstFrame).isNotNull();
		assertThat(this.jsonMapper.readTree(firstFrame))
			.isEqualTo(this.jsonMapper.readTree(controlRes.getBody()));
	}

	@Test
	void removedMemberViaApiStopsReceivingNewPostsWhileRemainingMemberStillReceives() throws Exception {
		String topicA = StompDestinations.groupMessages(this.groupA.getId());
		StompSession leaderSession = this.stompClient.connect(tokenOf(this.leaderA));
		StompSession memberSession = this.stompClient.connect(tokenOf(this.memberA));
		BlockingQueue<String> leaderQueue = subscribeAndWait(leaderSession, topicA);
		BlockingQueue<String> memberQueue = subscribeAndWait(memberSession, topicA);
		BlockingQueue<String> memberControlQueue = subscribeAndWait(memberSession, "/user/queue/notifications");

		ResponseEntity<Void> removeRes = this.restClient.delete()
			.uri("/api/groups/{groupId}/members/{userId}", this.groupA.getId(), this.memberA.getId())
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenOf(this.leaderA))
			.retrieve()
			.onStatus(HttpStatusCode::isError, (req, resp) -> {})
			.toBodilessEntity();
		assertThat(removeRes.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

		ResponseEntity<String> postAfterRemoval = postMessage(this.groupA.getId(), this.leaderA, "Tin sau khi loại");
		assertThat(postAfterRemoval.getStatusCode()).isEqualTo(HttpStatus.CREATED);

		// Tin đối chứng gửi riêng cho thành viên bị loại để chắc chắn luồng outbound đã xử lý xong khung trước đó.
		this.messagingTemplate.convertAndSendToUser(String.valueOf(this.memberA.getId()), "/queue/notifications",
				"doi-chung-loai");

		String leaderFrame = leaderQueue.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS);
		assertThat(leaderFrame).isNotNull();
		assertThat(this.jsonMapper.readTree(leaderFrame))
			.isEqualTo(this.jsonMapper.readTree(postAfterRemoval.getBody()));
		assertThat(memberControlQueue.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isEqualTo("doi-chung-loai");
		assertThat(memberQueue).isEmpty();
	}

	@Test
	void brokerFailureStillReturns201AndPersistsMessageInHistory() throws Exception {
		doThrow(new MessageDeliveryException("Giả lập lỗi broker")).when(this.messagingTemplate)
			.convertAndSend(anyString(), any(Object.class));

		ResponseEntity<String> postRes = postMessage(this.groupA.getId(), this.memberA, "Tin khi broker lỗi");
		assertThat(postRes.getStatusCode()).isEqualTo(HttpStatus.CREATED);

		JsonNode postJson = this.jsonMapper.readTree(postRes.getBody());
		long messageId = postJson.get("id").asLong();
		Map<String, Object> row = this.jdbcTemplate.queryForMap(
				"SELECT group_id, sender_id, content FROM messages WHERE id = ?", messageId);
		assertThat(((Number) row.get("group_id")).longValue()).isEqualTo(this.groupA.getId());
		assertThat(((Number) row.get("sender_id")).longValue()).isEqualTo(this.memberA.getId());
		assertThat(row.get("content")).isEqualTo("Tin khi broker lỗi");

		ResponseEntity<String> historyRes = this.restClient.get()
			.uri("/api/groups/{groupId}/messages?page=0&size=20", this.groupA.getId())
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenOf(this.leaderA))
			.retrieve()
			.toEntity(String.class);
		assertThat(historyRes.getStatusCode()).isEqualTo(HttpStatus.OK);
		JsonNode historyJson = this.jsonMapper.readTree(historyRes.getBody());
		assertThat(historyJson.get("items")).hasSize(1);
		assertThat(historyJson.get("items").get(0)).isEqualTo(postJson);
	}

	@Test
	void rolledBackTransactionEmitsNothingVerifiedByControlMessage() throws Exception {
		String topicA = StompDestinations.groupMessages(this.groupA.getId());
		StompSession sessionA = this.stompClient.connect(tokenOf(this.leaderA));
		BlockingQueue<String> queueA = subscribeAndWait(sessionA, topicA);

		this.transactionTemplate.executeWithoutResult(status -> {
			this.messageService.send(this.groupA.getId(), this.memberA.getId(),
					new SendMessageRequest("Tin bị rollback"));
			status.setRollbackOnly();
		});

		ResponseEntity<String> controlRes = postMessage(this.groupA.getId(), this.memberA, "Tin đối chứng sau rollback");
		assertThat(controlRes.getStatusCode()).isEqualTo(HttpStatus.CREATED);

		String firstFrame = queueA.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS);
		assertThat(firstFrame).isNotNull();
		assertThat(this.jsonMapper.readTree(firstFrame))
			.isEqualTo(this.jsonMapper.readTree(controlRes.getBody()));
	}

	private ResponseEntity<String> postMessage(Long groupId, User actor, String content) {
		String body = this.jsonMapper.writeValueAsString(Map.of("content", content));
		return postRawMessage(groupId, actor, body);
	}

	private ResponseEntity<String> postRawMessage(Long groupId, User actor, String jsonBody) {
		return this.restClient.post()
			.uri("/api/groups/{groupId}/messages", groupId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenOf(actor))
			.contentType(MediaType.APPLICATION_JSON)
			.body(jsonBody)
			.retrieve()
			.onStatus(HttpStatusCode::isError, (req, resp) -> {})
			.toEntity(String.class);
	}

	private BlockingQueue<String> subscribeAndWait(StompSession session, String destination) throws Exception {
		BlockingQueue<String> queue = this.stompClient.subscribe(session, destination);
		assertThat(this.subscribeTracker.awaitNext()).isEqualTo(destination);
		return queue;
	}

	private String tokenOf(User user) {
		return this.tokenService.issueAccessToken(user).getTokenValue();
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
			return this.destinations.poll(TIMEOUT_MS, TimeUnit.MILLISECONDS);
		}

		void clear() {
			this.destinations.clear();
		}

	}

}
