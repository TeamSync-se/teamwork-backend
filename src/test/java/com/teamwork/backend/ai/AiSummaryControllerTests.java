package com.teamwork.backend.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.message.MessageRepository;
import com.teamwork.backend.thread.ThreadTargetType;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * API AI tóm tắt trao đổi (#25 nguồn {@code GROUP_CHAT}, #84 nguồn {@code THREAD}), theo {@code docs/api/ai.md}.
 * <p>
 * Test không gọi Google: {@code app.ai.base-url} trỏ sang một máy chủ HTTP giả trên loopback, ghi lại request nhận
 * được và trả lời theo từng test. Nhờ vậy test kiểm tra được request thật mà backend gửi cho Gemini (đường dẫn, khóa
 * trong header, chỉ dẫn và đoạn hội thoại) và cách backend đổi lỗi của Gemini thành 502/503.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class AiSummaryControllerTests {

	private static final String SUMMARIES = "/api/groups/{groupId}/ai/summaries";

	private static final Instant T0 = Instant.parse("2026-12-01T08:00:00Z");

	private static final String API_KEY = "test-ai-key";

	private static final String GEMINI_PATH = "/v1beta/models/test-model:generateContent";

	private static final String TRANSCRIPT_HEADER = "Các tin nhắn cần tóm tắt, xếp từ cũ đến mới:";

	private static final String GROUP_CHAT = "{\"sourceType\":\"GROUP_CHAT\"}";

	private static final String NOT_FOUND_DETAIL = "Không tìm thấy nhóm";

	private static final FakeGemini GEMINI = FakeGemini.start();

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired JwtTokenService tokens;
	@Autowired WorkGroupRepository groups;
	@Autowired GroupMemberRepository memberships;
	@Autowired UserRepository users;
	@Autowired MessageRepository messages;

	private WorkGroup group;
	private User leader;
	private User member;

	@DynamicPropertySource
	static void aiProperties(DynamicPropertyRegistry registry) {
		registry.add("app.ai.base-url", GEMINI::baseUrl);
		registry.add("app.ai.timeout", () -> "1s");
	}

	@AfterAll
	static void stopGemini() {
		GEMINI.stop();
	}

	@BeforeEach
	void setUp() {
		GEMINI.reset();
		group = groups.save(new WorkGroup("Nhóm #25", null));
		leader = users.save(new User("Trần Hoàng Nam", "leader25@example.com", "test"));
		member = users.save(new User("Lê Thị Mai", "member25@example.com", "test"));
		memberships.save(new GroupMember(group, leader, GroupRole.LEADER));
		memberships.save(new GroupMember(group, member, GroupRole.MEMBER));
	}

	@AfterEach
	void cleanDatabase() {
		jdbc.update("DELETE FROM thread_messages");
		jdbc.update("DELETE FROM tasks");
		jdbc.update("DELETE FROM resources");
		messages.deleteAllInBatch();
		memberships.deleteAllInBatch();
		groups.deleteAllInBatch();
		users.deleteAllInBatch();
	}

	@ParameterizedTest
	@EnumSource(GroupRole.class)
	void leaderAndMemberGetSummaryOfGroupChat(GroupRole role) throws Exception {
		User actor = role == GroupRole.LEADER ? leader : member;
		User outsider = users.save(new User("Người ngoài", "outsider25@example.com", "test"));
		WorkGroup otherGroup = groups.save(new WorkGroup("Nhóm khác #25", null));
		memberships.save(new GroupMember(otherGroup, outsider, GroupRole.LEADER));
		insert(group, leader, "Mọi người xem giúp bố cục màn hình nhóm nhé.", T0);
		insert(otherGroup, outsider, "Tin của nhóm khác, không được đưa vào bản tóm tắt.", T0.plusSeconds(60));
		insert(group, member, "Mình đồng ý, nút trong modal để cách nhau 8px.", T0.plusSeconds(300));
		GEMINI.respond(200, "application/json", """
				{"candidates":[{"content":{"role":"model","parts":[
				  {"text":"Suy luận nội bộ của model","thought":true},
				  {"text":"  Nhóm thống nhất bố cục màn hình nhóm.\\n"},
				  {"text":"Nút trong modal cách nhau 8px.  "}]},"finishReason":"STOP"}],
				 "usageMetadata":{"totalTokenCount":42},"modelVersion":"test-model"}
				""");
		long before = countMessages();
		Instant requestedAt = Instant.now();

		String body = mvc.perform(summarize(actor, group.getId(), GROUP_CHAT))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.summary").value("Nhóm thống nhất bố cục màn hình nhóm.\nNút trong modal cách nhau 8px."))
			.andExpect(jsonPath("$.disclaimer").value(AiSummaryService.DISCLAIMER))
			.andExpect(jsonPath("$.sourceType").value("GROUP_CHAT"))
			.andExpect(jsonPath("$.messageCount").value(2))
			.andExpect(jsonPath("$.fromMessageAt").value("2026-12-01T08:00:00Z"))
			.andExpect(jsonPath("$.toMessageAt").value("2026-12-01T08:05:00Z"))
			.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

		Map<String, Object> json = JsonPath.read(body, "$");
		assertThat(json).containsEntry("targetType", null).containsEntry("targetId", null);
		assertThat(Instant.parse(JsonPath.read(body, "$.generatedAt"))).isBetween(requestedAt, Instant.now());
		assertThat(body).doesNotContain("Suy luận nội bộ");

		assertThat(GEMINI.requests()).singleElement().satisfies(request -> {
			assertThat(request.method()).isEqualTo("POST");
			assertThat(request.path()).isEqualTo(GEMINI_PATH);
			assertThat(request.query()).as("khóa không được gắn lên URL").isNull();
			assertThat(request.apiKey()).isEqualTo(API_KEY);
			assertThat(request.contentType()).startsWith("application/json");
			assertThat(JsonPath.<String>read(request.body(), "$.systemInstruction.parts[0].text"))
				.isEqualTo(GeminiSummarizer.SYSTEM_INSTRUCTION);
			assertThat(JsonPath.<List<Object>>read(request.body(), "$.contents")).hasSize(1);
			assertThat(JsonPath.<String>read(request.body(), "$.contents[0].role")).isEqualTo("user");
			assertThat(JsonPath.<String>read(request.body(), "$.contents[0].parts[0].text")).isEqualTo("""
					%s
					[15:00 01/12/2026] Trần Hoàng Nam: Mọi người xem giúp bố cục màn hình nhóm nhé.
					[15:05 01/12/2026] Lê Thị Mai: Mình đồng ý, nút trong modal để cách nhau 8px.""".formatted(
					TRANSCRIPT_HEADER));
		});
		assertThat(countMessages()).as("không lưu bản tóm tắt, không đổi tin nhắn").isEqualTo(before);
	}

	@Test
	void takesNewestMessagesUpToLimitWithDefaultOf50() throws Exception {
		for (int i = 0; i < 51; i++) {
			insert(group, leader, "Tin nhắn số %02d".formatted(i + 1), T0.plusSeconds(60L * i));
		}

		mvc.perform(summarize(member, group.getId(), GROUP_CHAT))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.messageCount").value(50))
			.andExpect(jsonPath("$.fromMessageAt").value("2026-12-01T08:01:00Z"))
			.andExpect(jsonPath("$.toMessageAt").value("2026-12-01T08:50:00Z"));
		assertThat(transcriptLines()).hasSize(51)
			.startsWith(TRANSCRIPT_HEADER, "[15:01 01/12/2026] Trần Hoàng Nam: Tin nhắn số 02")
			.endsWith("[15:50 01/12/2026] Trần Hoàng Nam: Tin nhắn số 51");

		GEMINI.reset();
		mvc.perform(summarize(member, group.getId(), "{\"sourceType\":\"GROUP_CHAT\",\"limit\":4}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.messageCount").value(4))
			.andExpect(jsonPath("$.fromMessageAt").value("2026-12-01T08:47:00Z"))
			.andExpect(jsonPath("$.toMessageAt").value("2026-12-01T08:50:00Z"));
		assertThat(transcriptLines()).containsExactly(TRANSCRIPT_HEADER,
				"[15:47 01/12/2026] Trần Hoàng Nam: Tin nhắn số 48", "[15:48 01/12/2026] Trần Hoàng Nam: Tin nhắn số 49",
				"[15:49 01/12/2026] Trần Hoàng Nam: Tin nhắn số 50", "[15:50 01/12/2026] Trần Hoàng Nam: Tin nhắn số 51");

		GEMINI.reset();
		mvc.perform(summarize(member, group.getId(), "{\"sourceType\":\"GROUP_CHAT\",\"limit\":100}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.messageCount").value(51))
			.andExpect(jsonPath("$.fromMessageAt").value("2026-12-01T08:00:00Z"));
	}

	@Test
	void filtersByInclusiveTimeRangeWithAnyOffset() throws Exception {
		for (int i = 0; i < 4; i++) {
			insert(group, member, "Tin nhắn phút thứ %d, đủ dài để tóm tắt".formatted(i), T0.plusSeconds(60L * i));
		}

		// from theo giờ Việt Nam, to theo UTC: lấy đúng hai đầu mút
		mvc.perform(summarize(member, group.getId(), """
				{"sourceType":"GROUP_CHAT","from":"2026-12-01T15:01:00+07:00","to":"2026-12-01T08:02:00Z"}"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.messageCount").value(2))
			.andExpect(jsonPath("$.fromMessageAt").value("2026-12-01T08:01:00Z"))
			.andExpect(jsonPath("$.toMessageAt").value("2026-12-01T08:02:00Z"));

		mvc.perform(summarize(member, group.getId(), """
				{"sourceType":"GROUP_CHAT","from":"2026-12-01T08:02:00Z"}"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.messageCount").value(2))
			.andExpect(jsonPath("$.fromMessageAt").value("2026-12-01T08:02:00Z"))
			.andExpect(jsonPath("$.toMessageAt").value("2026-12-01T08:03:00Z"));

		mvc.perform(summarize(member, group.getId(), """
				{"sourceType":"GROUP_CHAT","to":"2026-12-01T15:01:00+07:00"}"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.messageCount").value(2))
			.andExpect(jsonPath("$.fromMessageAt").value("2026-12-01T08:00:00Z"))
			.andExpect(jsonPath("$.toMessageAt").value("2026-12-01T08:01:00Z"));

		mvc.perform(summarize(member, group.getId(), """
				{"sourceType":"GROUP_CHAT","limit":2,"from":"2026-12-01T08:00:00Z"}"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.messageCount").value(2))
			.andExpect(jsonPath("$.fromMessageAt").value("2026-12-01T08:02:00Z"));

		assertThat(GEMINI.requests()).hasSize(4);
	}

	@Test
	void summarizesWhenContentReachesExactly50CharactersAfterStripping() throws Exception {
		insert(group, leader, "  " + "a".repeat(25) + " \n", T0);
		insert(group, member, "b".repeat(25), T0.plusSeconds(60));

		// targetType, targetId gửi null với GROUP_CHAT vẫn hợp lệ
		mvc.perform(summarize(member, group.getId(), """
				{"sourceType":"GROUP_CHAT","targetType":null,"targetId":null}"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.messageCount").value(2));
		assertThat(GEMINI.requests()).hasSize(1);
	}

	@Test
	void rejectsTooLittleContentWithoutCallingAi() throws Exception {
		// Không có tin nhắn nào
		expectInsufficientContent(GROUP_CHAT);

		// Chỉ một tin, dù dài
		insert(group, leader, "Một tin nhắn rất dài nhưng chỉ có một tin thì chưa đủ để tóm tắt trao đổi.", T0);
		expectInsufficientContent(GROUP_CHAT);

		// Hai tin nhưng tổng độ dài sau khi bỏ khoảng trắng chỉ 49 ký tự
		messages.deleteAllInBatch();
		insert(group, leader, "a".repeat(25), T0);
		insert(group, member, "  " + "b".repeat(24) + "  ", T0.plusSeconds(60));
		expectInsufficientContent(GROUP_CHAT);

		// Đủ nội dung nhưng phạm vi chỉ chọn được một tin
		insert(group, leader, "Tin nhắn thứ ba đủ dài để cả nhóm có nội dung tóm tắt.", T0.plusSeconds(120));
		expectInsufficientContent("{\"sourceType\":\"GROUP_CHAT\",\"limit\":1}");
		expectInsufficientContent("""
				{"sourceType":"GROUP_CHAT","from":"2026-12-01T08:02:00Z","to":"2026-12-01T08:02:00Z"}""");
		expectInsufficientContent("""
				{"sourceType":"GROUP_CHAT","from":"2026-12-02T00:00:00Z"}""");

		assertThat(GEMINI.requests()).isEmpty();
	}

	@Test
	void rejectsInvalidFieldsWithValidationError() throws Exception {
		expectValidationError("{}", "sourceType", "Nguồn tóm tắt không được để trống");
		expectValidationError("{\"sourceType\":null}", "sourceType", "Nguồn tóm tắt không được để trống");
		for (int limit : new int[] { 0, -1, 101 }) {
			expectValidationError("{\"sourceType\":\"GROUP_CHAT\",\"limit\":" + limit + "}", "limit",
					"Số tin nhắn tóm tắt phải từ 1 đến 100");
		}
		expectValidationError("""
				{"sourceType":"GROUP_CHAT","from":"2026-12-01T15:00:01+07:00","to":"2026-12-01T08:00:00Z"}""", "to",
				"Thời điểm kết thúc phải sau hoặc bằng thời điểm bắt đầu");
		expectValidationError("{\"sourceType\":\"GROUP_CHAT\",\"targetType\":\"RESOURCE\"}", "targetType",
				"Tóm tắt kênh tin nhắn nhóm không nhận targetType");
		expectValidationError("{\"sourceType\":\"GROUP_CHAT\",\"targetId\":5}", "targetId",
				"Tóm tắt kênh tin nhắn nhóm không nhận targetId");
		problem(mvc.perform(summarize(member, group.getId(), """
				{"sourceType":"GROUP_CHAT","targetType":"TASK","targetId":5,"limit":0}""")), 400, "VALIDATION_ERROR")
			.andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("targetType", "targetId", "limit")));

		// Lỗi đầu vào được kiểm tra trước quyền trong nhóm
		User outsider = users.save(new User("Người ngoài", "outsider25@example.com", "test"));
		expectValidationError(outsider, "{}", "sourceType", "Nguồn tóm tắt không được để trống");

		assertThat(GEMINI.requests()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{not-json", "", "[]", "{\"sourceType\":\"abc\"}", "{\"sourceType\":\"thread\"}",
			"{\"sourceType\":\"GROUP_CHAT\",\"limit\":\"abc\"}",
			"{\"sourceType\":\"GROUP_CHAT\",\"from\":\"2026-12-01T15:00:00\"}",
			"{\"sourceType\":\"GROUP_CHAT\",\"to\":\"2026-12-01\"}",
			"{\"sourceType\":\"GROUP_CHAT\",\"from\":1764576000}",
			"{\"sourceType\":\"GROUP_CHAT\",\"to\":\"abc\"}",
			"{\"sourceType\":\"GROUP_CHAT\",\"targetType\":\"abc\"}",
			"{\"sourceType\":\"GROUP_CHAT\",\"targetId\":\"abc\"}",
			"{\"sourceType\":\"THREAD\",\"targetType\":\"abc\",\"targetId\":1}",
			"{\"sourceType\":\"THREAD\",\"targetType\":\"resource\",\"targetId\":1}",
			"{\"sourceType\":\"THREAD\",\"targetType\":\"RESOURCE\",\"targetId\":\"abc\"}" })
	void rejectsMalformedBodyWithBadRequest(String body) throws Exception {
		problem(mvc.perform(summarize(member, group.getId(), body)), 400, "BAD_REQUEST")
			.andExpect(jsonPath("$.errors").doesNotExist());
		assertThat(GEMINI.requests()).isEmpty();
	}

	@Test
	void enforcesAuthMediaTypeAndPathVariable() throws Exception {
		problem(mvc.perform(post(SUMMARIES, group.getId()).contentType(MediaType.APPLICATION_JSON).content(GROUP_CHAT)),
				401, "UNAUTHORIZED");
		problem(mvc.perform(post(SUMMARIES, group.getId()).header(AUTHORIZATION, "Bearer khong-phai-jwt")
			.contentType(MediaType.APPLICATION_JSON)
			.content(GROUP_CHAT)), 401, "UNAUTHORIZED");
		// 401 được kiểm tra trước 415
		problem(mvc.perform(post(SUMMARIES, group.getId()).contentType(MediaType.TEXT_PLAIN).content("tóm tắt")), 401,
				"UNAUTHORIZED");

		problem(mvc.perform(authorizedPost(member, group.getId()).contentType(MediaType.TEXT_PLAIN).content(GROUP_CHAT)),
				415, "UNSUPPORTED_MEDIA_TYPE");
		problem(mvc.perform(authorizedPost(member, group.getId()).content(GROUP_CHAT)), 415, "UNSUPPORTED_MEDIA_TYPE");
		problem(mvc.perform(authorizedPost(member, "abc").contentType(MediaType.TEXT_PLAIN).content(GROUP_CHAT)), 415,
				"UNSUPPORTED_MEDIA_TYPE");

		problem(mvc.perform(summarize(member, "abc", GROUP_CHAT)), 400, "BAD_REQUEST");

		assertThat(GEMINI.requests()).isEmpty();
	}

	@Test
	void blocksOutsidersNonexistentGroupAndRemovedMembers() throws Exception {
		insert(group, leader, "Tin nhắn trong nhóm, người ngoài không được tóm tắt.", T0);
		insert(group, member, "Tin nhắn thứ hai, cũng không được gửi cho AI.", T0.plusSeconds(60));
		User outsider = users.save(new User("Người ngoài", "outsider25@example.com", "test"));
		WorkGroup otherGroup = groups.save(new WorkGroup("Nhóm khác #25", null));
		memberships.save(new GroupMember(otherGroup, outsider, GroupRole.LEADER));

		expectNotFound(outsider, group.getId());
		expectNotFound(member, otherGroup.getId());
		expectNotFound(member, otherGroup.getId() + 1000);

		jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?", group.getId(), member.getId());
		expectNotFound(member, group.getId());

		assertThat(GEMINI.requests()).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({ "LEADER, RESOURCE", "LEADER, TASK", "MEMBER, RESOURCE", "MEMBER, TASK" })
	void leaderAndMemberGetSummaryOfThread(GroupRole role, ThreadTargetType targetType) throws Exception {
		User actor = role == GroupRole.LEADER ? leader : member;
		long targetId = insertTarget(group, targetType);
		insertReply(group, targetType, targetId, leader, "Mọi người xem giúp bản thiết kế màn hình nhóm nhé.", T0);
		insertReply(group, targetType, targetId, member, "Mình đã xem, cần bổ sung trạng thái lỗi cho form.",
				T0.plusSeconds(300));
		long before = countReplies();

		mvc.perform(summarize(actor, group.getId(), thread(targetType, targetId)))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.summary").value("Bản tóm tắt giả"))
			.andExpect(jsonPath("$.disclaimer").value(AiSummaryService.DISCLAIMER))
			.andExpect(jsonPath("$.sourceType").value("THREAD"))
			.andExpect(jsonPath("$.targetType").value(targetType.name()))
			.andExpect(jsonPath("$.targetId").value(targetId))
			.andExpect(jsonPath("$.messageCount").value(2))
			.andExpect(jsonPath("$.fromMessageAt").value("2026-12-01T08:00:00Z"))
			.andExpect(jsonPath("$.toMessageAt").value("2026-12-01T08:05:00Z"));

		assertThat(GEMINI.requests()).hasSize(1);
		assertThat(transcriptLines()).containsExactly(TRANSCRIPT_HEADER,
				"[15:00 01/12/2026] Trần Hoàng Nam: Mọi người xem giúp bản thiết kế màn hình nhóm nhé.",
				"[15:05 01/12/2026] Lê Thị Mai: Mình đã xem, cần bổ sung trạng thái lỗi cho form.");
		assertThat(countReplies()).as("không lưu bản tóm tắt, không đổi phản hồi").isEqualTo(before);
	}

	@Test
	void threadSummaryReadsOnlyThatThread() throws Exception {
		// RESOURCE và TASK cùng id là hai thread khác nhau.
		long sameId = 84_000_001L;
		insertTargetWithId(group, ThreadTargetType.RESOURCE, sameId);
		insertTargetWithId(group, ThreadTargetType.TASK, sameId);
		long otherResource = insertTarget(group, ThreadTargetType.RESOURCE);
		WorkGroup otherGroup = groups.save(new WorkGroup("Nhóm khác #84", null));
		for (int i = 0; i < 4; i++) {
			insertReply(group, ThreadTargetType.RESOURCE, sameId, (i % 2 == 0) ? leader : member,
					"Phản hồi số %d của thread tài nguyên, đủ dài để tóm tắt.".formatted(i + 1),
					T0.plusSeconds(60L * i));
		}
		insertReply(group, ThreadTargetType.TASK, sameId, member, "Phản hồi của nhiệm vụ cùng id, không được lẫn.",
				T0.plusSeconds(30));
		insertReply(group, ThreadTargetType.TASK, sameId, leader, "Phản hồi thứ hai của nhiệm vụ cùng id đó.",
				T0.plusSeconds(400));
		insertReply(group, ThreadTargetType.RESOURCE, otherResource, member, "Phản hồi của một tài nguyên khác.",
				T0.plusSeconds(90));
		insertReply(otherGroup, ThreadTargetType.RESOURCE, sameId, leader, "Phản hồi nằm ở nhóm khác.",
				T0.plusSeconds(100));
		insert(group, leader, "Tin nhắn kênh nhóm, không thuộc thread nào.", T0.plusSeconds(120));

		// Không giới hạn: đủ bốn phản hồi của đúng thread, xếp từ cũ đến mới.
		mvc.perform(summarize(member, group.getId(), thread(ThreadTargetType.RESOURCE, sameId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.messageCount").value(4))
			.andExpect(jsonPath("$.fromMessageAt").value("2026-12-01T08:00:00Z"))
			.andExpect(jsonPath("$.toMessageAt").value("2026-12-01T08:03:00Z"));
		assertThat(transcriptLines()).containsExactly(TRANSCRIPT_HEADER,
				"[15:00 01/12/2026] Trần Hoàng Nam: Phản hồi số 1 của thread tài nguyên, đủ dài để tóm tắt.",
				"[15:01 01/12/2026] Lê Thị Mai: Phản hồi số 2 của thread tài nguyên, đủ dài để tóm tắt.",
				"[15:02 01/12/2026] Trần Hoàng Nam: Phản hồi số 3 của thread tài nguyên, đủ dài để tóm tắt.",
				"[15:03 01/12/2026] Lê Thị Mai: Phản hồi số 4 của thread tài nguyên, đủ dài để tóm tắt.");

		// limit lấy các phản hồi gần nhất.
		mvc.perform(summarize(member, group.getId(), thread(ThreadTargetType.RESOURCE, sameId, "\"limit\":2")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.messageCount").value(2))
			.andExpect(jsonPath("$.fromMessageAt").value("2026-12-01T08:02:00Z"));
		assertThat(transcriptLines()).hasSize(3)
			.endsWith("[15:03 01/12/2026] Lê Thị Mai: Phản hồi số 4 của thread tài nguyên, đủ dài để tóm tắt.");

		// [from, to] tính cả hai đầu, hai đầu khác offset vẫn so đúng.
		mvc.perform(summarize(member, group.getId(), thread(ThreadTargetType.RESOURCE, sameId,
				"\"from\":\"2026-12-01T15:01:00+07:00\",\"to\":\"2026-12-01T08:02:00Z\"")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.messageCount").value(2))
			.andExpect(jsonPath("$.fromMessageAt").value("2026-12-01T08:01:00Z"))
			.andExpect(jsonPath("$.toMessageAt").value("2026-12-01T08:02:00Z"));

		// Thread của TASK cùng id chỉ có phản hồi của nó.
		mvc.perform(summarize(member, group.getId(), thread(ThreadTargetType.TASK, sameId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.targetType").value("TASK"))
			.andExpect(jsonPath("$.messageCount").value(2));
		assertThat(transcriptLines()).containsExactly(TRANSCRIPT_HEADER,
				"[15:00 01/12/2026] Lê Thị Mai: Phản hồi của nhiệm vụ cùng id, không được lẫn.",
				"[15:06 01/12/2026] Trần Hoàng Nam: Phản hồi thứ hai của nhiệm vụ cùng id đó.");

		assertThat(GEMINI.requests()).hasSize(4);
	}

	@Test
	void rejectsThreadWithoutTargetWithValidationError() throws Exception {
		long resourceId = insertTarget(group, ThreadTargetType.RESOURCE);
		expectValidationError("{\"sourceType\":\"THREAD\",\"targetId\":" + resourceId + "}", "targetType",
				"Loại đối tượng không được để trống");
		expectValidationError("{\"sourceType\":\"THREAD\",\"targetType\":null,\"targetId\":" + resourceId + "}",
				"targetType", "Loại đối tượng không được để trống");
		expectValidationError("{\"sourceType\":\"THREAD\",\"targetType\":\"RESOURCE\"}", "targetId",
				"Mã đối tượng không được để trống");
		for (long targetId : new long[] { 0, -1 }) {
			expectValidationError(thread(ThreadTargetType.RESOURCE, targetId), "targetId",
					"Mã đối tượng phải lớn hơn 0");
		}
		problem(mvc.perform(summarize(member, group.getId(), "{\"sourceType\":\"THREAD\"}")), 400, "VALIDATION_ERROR")
			.andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("targetType", "targetId")));

		// Lỗi đầu vào được kiểm tra trước quyền trong nhóm
		User outsider = users.save(new User("Người ngoài", "outsider84@example.com", "test"));
		expectValidationError(outsider, thread(ThreadTargetType.TASK, 0), "targetId", "Mã đối tượng phải lớn hơn 0");

		assertThat(GEMINI.requests()).isEmpty();
	}

	@Test
	void rejectsThreadWithTooLittleContentWithoutCallingAi() throws Exception {
		long taskId = insertTarget(group, ThreadTargetType.TASK);
		String body = thread(ThreadTargetType.TASK, taskId);

		// Thread chưa có phản hồi nào
		expectInsufficientContent(body);

		// Chỉ một phản hồi, dù dài
		insertReply(group, ThreadTargetType.TASK, taskId, leader,
				"Một phản hồi rất dài nhưng chỉ có một phản hồi thì chưa đủ để tóm tắt thread.", T0);
		expectInsufficientContent(body);

		// Hai phản hồi nhưng tổng độ dài sau khi bỏ khoảng trắng chỉ 49 ký tự
		jdbc.update("DELETE FROM thread_messages");
		insertReply(group, ThreadTargetType.TASK, taskId, leader, "a".repeat(25), T0);
		insertReply(group, ThreadTargetType.TASK, taskId, member, "  " + "b".repeat(24) + "  ", T0.plusSeconds(60));
		expectInsufficientContent(body);

		// Tin nhắn kênh nhóm không được tính vào nội dung của thread
		insert(group, leader, "Tin nhắn kênh nhóm dài, không được tính vào nội dung của thread.", T0.plusSeconds(120));
		expectInsufficientContent(body);

		assertThat(GEMINI.requests()).isEmpty();
	}

	@Test
	void threadNotFoundForMissingDeletedOrForeignTargetAndOutsiders() throws Exception {
		long resourceId = insertTarget(group, ThreadTargetType.RESOURCE);
		long taskId = insertTarget(group, ThreadTargetType.TASK);
		insertEnoughReplies(group, ThreadTargetType.RESOURCE, resourceId);
		insertEnoughReplies(group, ThreadTargetType.TASK, taskId);
		User outsider = users.save(new User("Người ngoài", "outsider84@example.com", "test"));
		WorkGroup otherGroup = groups.save(new WorkGroup("Nhóm khác #84", null));
		memberships.save(new GroupMember(otherGroup, outsider, GroupRole.LEADER));
		long foreignResource = insertTarget(otherGroup, ThreadTargetType.RESOURCE);
		long foreignTask = insertTarget(otherGroup, ThreadTargetType.TASK);
		insertEnoughReplies(otherGroup, ThreadTargetType.RESOURCE, foreignResource);
		insertEnoughReplies(otherGroup, ThreadTargetType.TASK, foreignTask);

		// Đối tượng thuộc nhóm khác hoặc không tồn tại
		expectNotFound(member, group.getId(), thread(ThreadTargetType.RESOURCE, foreignResource),
				"Không tìm thấy tài nguyên");
		expectNotFound(member, group.getId(), thread(ThreadTargetType.TASK, foreignTask), "Không tìm thấy nhiệm vụ");
		expectNotFound(member, group.getId(), thread(ThreadTargetType.RESOURCE, 84_999_999L),
				"Không tìm thấy tài nguyên");
		expectNotFound(member, group.getId(), thread(ThreadTargetType.TASK, 84_999_999L), "Không tìm thấy nhiệm vụ");

		// Người ngoài nhóm, nhóm không tồn tại, thành viên vừa bị loại
		expectNotFound(outsider, group.getId(), thread(ThreadTargetType.RESOURCE, resourceId), NOT_FOUND_DETAIL);
		expectNotFound(member, otherGroup.getId(), thread(ThreadTargetType.RESOURCE, foreignResource),
				NOT_FOUND_DETAIL);
		expectNotFound(member, otherGroup.getId() + 1000, thread(ThreadTargetType.TASK, taskId), NOT_FOUND_DETAIL);
		jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?", group.getId(), member.getId());
		expectNotFound(member, group.getId(), thread(ThreadTargetType.TASK, taskId), NOT_FOUND_DETAIL);

		// Đối tượng đã bị xóa: phản hồi cũ còn trong thread_messages nhưng không tóm tắt được nữa
		jdbc.update("DELETE FROM resources WHERE id = ?", resourceId);
		jdbc.update("DELETE FROM tasks WHERE id = ?", taskId);
		expectNotFound(leader, group.getId(), thread(ThreadTargetType.RESOURCE, resourceId),
				"Không tìm thấy tài nguyên");
		expectNotFound(leader, group.getId(), thread(ThreadTargetType.TASK, taskId), "Không tìm thấy nhiệm vụ");

		assertThat(GEMINI.requests()).isEmpty();
	}

	static Stream<Arguments> unusableGeminiResponses() {
		return Stream.of(
				Arguments.of(429, "application/json",
						"{\"error\":{\"code\":429,\"message\":\"Resource exhausted\",\"status\":\"RESOURCE_EXHAUSTED\"}}"),
				Arguments.of(500, "application/json", "{\"error\":{\"code\":500,\"status\":\"INTERNAL\"}}"),
				Arguments.of(400, "application/json", "{\"error\":{\"code\":400,\"status\":\"INVALID_ARGUMENT\"}}"),
				Arguments.of(404, "application/json", "{\"error\":{\"code\":404,\"status\":\"NOT_FOUND\"}}"),
				Arguments.of(200, "application/json", "{}"),
				Arguments.of(200, "application/json", "{\"candidates\":[]}"),
				Arguments.of(200, "application/json", "{\"candidates\":[{\"finishReason\":\"SAFETY\"}]}"),
				Arguments.of(200, "application/json", "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\" \\n \"}]}}]}"),
				Arguments.of(200, "application/json",
						"{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Chỉ có suy luận\",\"thought\":true}]}}]}"),
				Arguments.of(200, "application/json", "khong-phai-json"),
				Arguments.of(200, "text/html", "<html><body>Lỗi</body></html>"));
	}

	@ParameterizedTest
	@MethodSource("unusableGeminiResponses")
	void unusableAiResponseReturns502(int status, String contentType, String body, CapturedOutput output)
			throws Exception {
		insertEnoughMessages();
		GEMINI.respond(status, contentType, body);
		long before = countMessages();

		expectAiFailure(502, GeminiSummarizer.ERROR_MESSAGE);

		assertThat(GEMINI.requests()).hasSize(1);
		assertThat(countMessages()).isEqualTo(before);
		assertThat(output).doesNotContain(API_KEY);
	}

	@Test
	void aiTimeoutReturns503(CapturedOutput output) throws Exception {
		insertEnoughMessages();
		GEMINI.delay(Duration.ofSeconds(2));

		expectAiFailure(503, GeminiSummarizer.UNAVAILABLE_MESSAGE);

		assertThat(GEMINI.requests()).hasSize(1);
		assertThat(output).doesNotContain(API_KEY);
	}

	@ParameterizedTest
	@ValueSource(ints = { 0, 10 })
	void aiTimeoutWhileReadingBodyReturns503(int sentBytes, CapturedOutput output) throws Exception {
		insertEnoughMessages();
		// Gemini đã trả header 200 (kèm sentBytes byte đầu của JSON) rồi chậm phần còn lại quá AI_TIMEOUT
		GEMINI.stallBody(sentBytes);

		expectAiFailure(503, GeminiSummarizer.UNAVAILABLE_MESSAGE);

		assertThat(GEMINI.requests()).hasSize(1);
		assertThat(output).doesNotContain(API_KEY);
	}

	@Test
	void droppedConnectionReturns503(CapturedOutput output) throws Exception {
		insertEnoughMessages();
		GEMINI.dropConnection();

		expectAiFailure(503, GeminiSummarizer.UNAVAILABLE_MESSAGE);

		assertThat(GEMINI.requests()).hasSize(1);
		assertThat(output).doesNotContain(API_KEY);
	}

	@Test
	void connectionDroppedWhileReadingBodyReturns503(CapturedOutput output) throws Exception {
		insertEnoughMessages();
		GEMINI.dropMidBody(10);

		expectAiFailure(503, GeminiSummarizer.UNAVAILABLE_MESSAGE);

		assertThat(GEMINI.requests()).hasSize(1);
		assertThat(output).doesNotContain(API_KEY);
	}

	private void expectAiFailure(int status, String detail) throws Exception {
		problem(mvc.perform(summarize(member, group.getId(), GROUP_CHAT)), status, "EXTERNAL_SERVICE_ERROR")
			.andExpect(jsonPath("$.detail").value(detail))
			.andExpect(content().string(not(containsString(API_KEY))));
	}

	private void expectInsufficientContent(String body) throws Exception {
		problem(mvc.perform(summarize(member, group.getId(), body)), 400, "INSUFFICIENT_CONTENT")
			.andExpect(jsonPath("$.detail").value(AiErrorCode.INSUFFICIENT_CONTENT.defaultMessage()))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	private void expectValidationError(String body, String field, String message) throws Exception {
		expectValidationError(member, body, field, message);
	}

	private void expectValidationError(User user, String body, String field, String message) throws Exception {
		problem(mvc.perform(summarize(user, group.getId(), body)), 400, "VALIDATION_ERROR")
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value(field))
			.andExpect(jsonPath("$.errors[0].message").value(message));
	}

	private void expectNotFound(User user, Object groupId) throws Exception {
		problem(mvc.perform(summarize(user, groupId, GROUP_CHAT)), 404, "NOT_FOUND")
			.andExpect(jsonPath("$.detail").value(NOT_FOUND_DETAIL));
	}

	private void insertEnoughMessages() {
		insert(group, leader, "Mọi người xem giúp bố cục màn hình nhóm nhé.", T0);
		insert(group, member, "Mình đồng ý, nút trong modal để cách nhau 8px.", T0.plusSeconds(60));
	}

	/** Các dòng của đoạn hội thoại backend đã gửi cho Gemini ở request gần nhất. */
	private static List<String> transcriptLines() {
		String body = GEMINI.requests().getLast().body();
		return JsonPath.<String>read(body, "$.contents[0].parts[0].text").lines().toList();
	}

	private long insert(WorkGroup owner, User sender, String content, Instant createdAt) {
		return jdbc.queryForObject("""
				INSERT INTO messages (group_id, sender_id, content, created_at)
				VALUES (?, ?, ?, ?)
				RETURNING id
				""", Long.class, owner.getId(), sender.getId(), content, Timestamp.from(createdAt));
	}

	private long countMessages() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM messages", Long.class);
	}

	private void expectNotFound(User user, Object groupId, String body, String detail) throws Exception {
		problem(mvc.perform(summarize(user, groupId, body)), 404, "NOT_FOUND")
			.andExpect(jsonPath("$.detail").value(detail));
	}

	/** Body tóm tắt thread của một đối tượng; {@code extra} là các trường JSON thêm vào, ví dụ {@code "limit":2}. */
	private static String thread(ThreadTargetType targetType, long targetId, String... extra) {
		StringBuilder body = new StringBuilder("{\"sourceType\":\"THREAD\",\"targetType\":\"%s\",\"targetId\":%d"
			.formatted(targetType.name(), targetId));
		for (String field : extra) {
			body.append(',').append(field);
		}
		return body.append('}').toString();
	}

	private long insertTarget(WorkGroup owner, ThreadTargetType targetType) {
		if (targetType == ThreadTargetType.RESOURCE) {
			return jdbc.queryForObject("""
					INSERT INTO resources (group_id, uploader_id, file_name, content_type, size_bytes, storage_key)
					VALUES (?, ?, 'thiet-ke.pdf', 'application/pdf', 128, ?)
					RETURNING id
					""", Long.class, owner.getId(), leader.getId(), "test/" + UUID.randomUUID());
		}
		return jdbc.queryForObject("""
				INSERT INTO tasks (group_id, title, due_date, status, assignee_id, creator_id)
				VALUES (?, 'Thiết kế màn hình nhóm', '2026-12-25', 'TODO', ?, ?)
				RETURNING id
				""", Long.class, owner.getId(), member.getId(), leader.getId());
	}

	private void insertTargetWithId(WorkGroup owner, ThreadTargetType targetType, long id) {
		if (targetType == ThreadTargetType.RESOURCE) {
			jdbc.update("""
					INSERT INTO resources (id, group_id, uploader_id, file_name, content_type, size_bytes, storage_key)
					VALUES (?, ?, ?, 'thiet-ke.pdf', 'application/pdf', 128, ?)
					""", id, owner.getId(), leader.getId(), "test/" + UUID.randomUUID());
			return;
		}
		jdbc.update("""
				INSERT INTO tasks (id, group_id, title, due_date, status, assignee_id, creator_id)
				VALUES (?, ?, 'Thiết kế màn hình nhóm', '2026-12-25', 'TODO', ?, ?)
				""", id, owner.getId(), member.getId(), leader.getId());
	}

	private long insertReply(WorkGroup owner, ThreadTargetType targetType, long targetId, User sender, String content,
			Instant createdAt) {
		return jdbc.queryForObject("""
				INSERT INTO thread_messages (group_id, target_type, target_id, sender_id, content, created_at)
				VALUES (?, ?, ?, ?, ?, ?)
				RETURNING id
				""", Long.class, owner.getId(), targetType.name(), targetId, sender.getId(), content,
				Timestamp.from(createdAt));
	}

	/** Hai phản hồi đủ nội dung, để lỗi 404 không bị lẫn với {@code INSUFFICIENT_CONTENT}. */
	private void insertEnoughReplies(WorkGroup owner, ThreadTargetType targetType, long targetId) {
		insertReply(owner, targetType, targetId, leader, "Mọi người xem giúp bản thiết kế màn hình nhóm nhé.", T0);
		insertReply(owner, targetType, targetId, member, "Mình đã xem, cần bổ sung trạng thái lỗi cho form.",
				T0.plusSeconds(60));
	}

	private long countReplies() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM thread_messages", Long.class);
	}

	private MockHttpServletRequestBuilder summarize(User user, Object groupId, String body) {
		return authorizedPost(user, groupId).contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private MockHttpServletRequestBuilder authorizedPost(User user, Object groupId) {
		return post(SUMMARIES, groupId).header(AUTHORIZATION,
				"Bearer " + tokens.issueAccessToken(user).getTokenValue());
	}

	private static ResultActions problem(ResultActions result, int status, String code) throws Exception {
		return result.andExpect(status().is(status))
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value(code));
	}

	/**
	 * Máy chủ Gemini giả chạy trên loopback. Mỗi request được ghi lại; cách trả lời đặt bằng {@link #respond},
	 * {@link #delay}, {@link #stallBody}, {@link #dropConnection} hoặc {@link #dropMidBody}, và trở về mặc định (200 với
	 * một bản tóm tắt) sau {@link #reset}.
	 */
	private static final class FakeGemini {

		private static final String DEFAULT_BODY = """
				{"candidates":[{"content":{"role":"model","parts":[{"text":"Bản tóm tắt giả"}]}}]}""";

		/** Lâu hơn {@code app.ai.timeout} của test (1 giây). */
		private static final Duration STALL = Duration.ofSeconds(2);

		private final HttpServer server;

		private final ExecutorService executor;

		private final List<RecordedRequest> requests = new CopyOnWriteArrayList<>();

		private volatile int status;

		private volatile String contentType;

		private volatile String body;

		private volatile Duration delay;

		private volatile boolean drop;

		/** Số byte đầu của body được gửi trước khi ngắt; -1 là gửi đủ. */
		private volatile int cutAfter;

		/** Sau khi ngắt body: true thì chờ quá thời gian chờ của backend, false thì đóng kết nối ngay. */
		private volatile boolean stallAfterCut;

		private FakeGemini(HttpServer server, ExecutorService executor) {
			this.server = server;
			this.executor = executor;
			reset();
		}

		static FakeGemini start() {
			try {
				HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
				ExecutorService executor = Executors.newCachedThreadPool();
				FakeGemini gemini = new FakeGemini(server, executor);
				server.setExecutor(executor);
				server.createContext("/", gemini::handle);
				server.start();
				return gemini;
			}
			catch (IOException ex) {
				throw new IllegalStateException("Không bật được máy chủ Gemini giả", ex);
			}
		}

		String baseUrl() {
			return "http://" + InetAddress.getLoopbackAddress().getHostAddress() + ":" + this.server.getAddress().getPort();
		}

		void stop() {
			this.server.stop(0);
			this.executor.shutdownNow();
		}

		void reset() {
			this.requests.clear();
			this.status = 200;
			this.contentType = "application/json";
			this.body = DEFAULT_BODY;
			this.delay = Duration.ZERO;
			this.drop = false;
			this.cutAfter = -1;
			this.stallAfterCut = false;
		}

		void respond(int status, String contentType, String body) {
			this.status = status;
			this.contentType = contentType;
			this.body = body;
		}

		void delay(Duration delay) {
			this.delay = delay;
		}

		void dropConnection() {
			this.drop = true;
		}

		/** Gửi header và {@code sentBytes} byte đầu của body, rồi không gửi tiếp cho tới khi backend hết thời gian chờ. */
		void stallBody(int sentBytes) {
			this.cutAfter = sentBytes;
			this.stallAfterCut = true;
		}

		/** Gửi header và {@code sentBytes} byte đầu của body, rồi đóng kết nối. */
		void dropMidBody(int sentBytes) {
			this.cutAfter = sentBytes;
			this.stallAfterCut = false;
		}

		List<RecordedRequest> requests() {
			return List.copyOf(this.requests);
		}

		private void handle(HttpExchange exchange) throws IOException {
			try (exchange) {
				String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
				this.requests.add(new RecordedRequest(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
						exchange.getRequestURI().getRawQuery(), exchange.getRequestHeaders().getFirst("x-goog-api-key"),
						exchange.getRequestHeaders().getFirst("Content-Type"), requestBody));
				if (this.drop) {
					// Đóng kết nối khi chưa gửi header nào: client nhận kết nối bị đóng giữa chừng.
					return;
				}
				if (!this.delay.isZero()) {
					Thread.sleep(this.delay);
				}
				byte[] response = this.body.getBytes(StandardCharsets.UTF_8);
				int cut = this.cutAfter;
				boolean stall = this.stallAfterCut;
				exchange.getResponseHeaders().set("Content-Type", this.contentType + "; charset=UTF-8");
				exchange.sendResponseHeaders(this.status, response.length);
				OutputStream out = exchange.getResponseBody();
				if (cut < 0) {
					try (out) {
						out.write(response);
					}
					return;
				}
				// Header (và phần body đã ghi) tới backend ngay, phần còn lại không bao giờ được gửi.
				out.write(response, 0, cut);
				out.flush();
				if (stall) {
					Thread.sleep(STALL);
				}
				// Đóng exchange khi body chưa đủ Content-Length thì kết nối bị đóng giữa chừng.
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
			catch (IOException ex) {
				// Lỗi ghi do test cố ý ngắt body hoặc backend đã bỏ kết nối: phía cần kiểm tra là backend.
			}
		}

	}

	private record RecordedRequest(String method, String path, String query, String apiKey, String contentType,
			String body) {
	}

}
