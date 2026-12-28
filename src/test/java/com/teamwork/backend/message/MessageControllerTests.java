package com.teamwork.backend.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MessageControllerTests {

	private static final String MESSAGES = "/api/groups/{groupId}/messages";
	private static final Instant T0 = Instant.parse("2026-12-01T08:00:00Z");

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

	@BeforeEach
	void setUp() {
		group = groups.save(new WorkGroup("Nhóm #16", null));
		leader = users.save(new User("Trần Hoàng Nam", "leader16@example.com", "test"));
		member = users.save(new User("Lê Thị Mai", "member16@example.com", "test"));
		memberships.save(new GroupMember(group, leader, GroupRole.LEADER));
		memberships.save(new GroupMember(group, member, GroupRole.MEMBER));
	}

	@AfterEach
	void cleanDatabase() {
		messages.deleteAllInBatch();
		memberships.deleteAllInBatch();
		groups.deleteAllInBatch();
		users.deleteAllInBatch();
	}

	@ParameterizedTest
	@EnumSource(GroupRole.class)
	void leaderAndMemberCanSendStrippedMultilineMessage(GroupRole role) throws Exception {
		User actor = role == GroupRole.LEADER ? leader : member;
		String rawContent = "  \n Xin chào cả nhóm!\nDòng 2 giữ nguyên \t ";
		String expectedContent = "Xin chào cả nhóm!\nDòng 2 giữ nguyên";

		String body = mvc.perform(authorizedPost(MESSAGES, actor, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonContent(rawContent)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.groupId").value(group.getId()))
			.andExpect(jsonPath("$.content").value(expectedContent))
			.andExpect(jsonPath("$.sender.id").value(actor.getId()))
			.andExpect(jsonPath("$.sender.fullName").value(actor.getFullName()))
			.andExpect(jsonPath("$.createdAt").isNotEmpty())
			.andReturn().getResponse().getContentAsString();

		Number id = JsonPath.read(body, "$.id");
		Map<String, Object> row = jdbc.queryForMap(
				"SELECT group_id, sender_id, content FROM messages WHERE id = ?", id.longValue());
		assertThat(((Number) row.get("group_id")).longValue()).isEqualTo(group.getId());
		assertThat(((Number) row.get("sender_id")).longValue()).isEqualTo(actor.getId());
		assertThat(row.get("content")).isEqualTo(expectedContent);
	}

	@Test
	void rejectsInvalidMessageContentWithoutPersisting() throws Exception {
		long before = countMessages();

		for (String json : List.of(
				"{\"content\":\"\"}",
				"{\"content\":\"  \\n\\t \"}",
				"{}",
				"{\"content\":null}")) {
			problem(mvc.perform(authorizedPost(MESSAGES, member, group.getId())
					.contentType(MediaType.APPLICATION_JSON)
					.content(json)), 400, "VALIDATION_ERROR")
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("content"))
				.andExpect(jsonPath("$.errors[0].message").value("Tin nhắn không được để trống"));
		}

		problem(mvc.perform(authorizedPost(MESSAGES, member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonContent("a".repeat(2001)))), 400, "VALIDATION_ERROR")
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("content"));

		assertThat(countMessages()).isEqualTo(before);
	}

	@Test
	void enforces2000CharacterBoundaryAfterStripping() throws Exception {
		String exact2000 = "a".repeat(2000);
		mvc.perform(authorizedPost(MESSAGES, member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonContent(exact2000)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.content").value(exact2000));

		// 2000 ký tự kèm khoảng trắng hai đầu: strip trước khi kiểm tra @Size nên vẫn hợp lệ.
		mvc.perform(authorizedPost(MESSAGES, member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonContent("  \n" + exact2000 + "\t  ")))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.content").value(exact2000));

		problem(mvc.perform(authorizedPost(MESSAGES, member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonContent("a".repeat(2001)))), 400, "VALIDATION_ERROR")
			.andExpect(jsonPath("$.errors[0].field").value("content"));
	}

	@Test
	void listsMessagesNewestFirstWithStablePagingAndBoundaryCases() throws Exception {
		// Nhóm chưa có tin nhắn -> 200 items rỗng
		mvc.perform(authorizedGet(MESSAGES, member, group.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(0)))
			.andExpect(jsonPath("$.totalItems").value(0))
			.andExpect(jsonPath("$.totalPages").value(0));

		long first = insert(group, leader, "Tin 1", T0);
		long tieA = insert(group, leader, "Tie A", T0.plusSeconds(60));
		long tieB = insert(group, member, "Tie B", T0.plusSeconds(60));
		long tieC = insert(group, leader, "Tie C", T0.plusSeconds(60));
		long last = insert(group, member, "Tin cuối", T0.plusSeconds(120));

		List<Long> seen = new ArrayList<>();
		for (int page = 0; page < 3; page++) {
			String body = mvc.perform(authorizedGet(MESSAGES + "?page={page}&size=2", member, group.getId(), page))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(page))
				.andExpect(jsonPath("$.size").value(2))
				.andExpect(jsonPath("$.totalItems").value(5))
				.andExpect(jsonPath("$.totalPages").value(3))
				.andReturn().getResponse().getContentAsString();
			List<Number> ids = JsonPath.read(body, "$.items[*].id");
			ids.forEach(id -> seen.add(id.longValue()));
		}
		assertThat(seen).containsExactly(last, tieC, tieB, tieA, first);

		// Page vượt số trang -> 200 items rỗng
		mvc.perform(authorizedGet(MESSAGES + "?page=3&size=2", member, group.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(0)))
			.andExpect(jsonPath("$.totalItems").value(5));

		// Offset vượt Integer.MAX_VALUE -> 200 items rỗng
		mvc.perform(authorizedGet(MESSAGES + "?page={page}&size=100", member, group.getId(), Integer.MAX_VALUE))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(0)))
			.andExpect(jsonPath("$.totalItems").value(5));

		invalidParameter(mvc.perform(authorizedGet(MESSAGES + "?page=-1", member, group.getId())), "page");
		invalidParameter(mvc.perform(authorizedGet(MESSAGES + "?size=0", member, group.getId())), "size");
		invalidParameter(mvc.perform(authorizedGet(MESSAGES + "?size=101", member, group.getId())), "size");
	}

	@Test
	void newlyJoinedMemberSeesMessagesSentBeforeJoining() throws Exception {
		long oldMessageId = insert(group, leader, "Tin nhắn cũ trước khi vào nhóm", T0);
		User newcomer = users.save(new User("Phạm Đức An", "newcomer16@example.com", "test"));
		memberships.save(new GroupMember(group, newcomer, GroupRole.MEMBER));

		mvc.perform(authorizedGet(MESSAGES, newcomer, group.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].id", contains((int) oldMessageId)))
			.andExpect(jsonPath("$.items[0].content").value("Tin nhắn cũ trước khi vào nhóm"));
	}

	@Test
	void enforcesAuthBadRequestAndUnsupportedMediaType() throws Exception {
		problem(get(MESSAGES, group.getId()), 401, "UNAUTHORIZED");
		problem(post(MESSAGES, group.getId()).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"hi\"}"),
				401, "UNAUTHORIZED");

		problem(mvc.perform(authorizedGet(MESSAGES, member, "abc")), 400, "BAD_REQUEST");
		problem(mvc.perform(authorizedGet(MESSAGES + "?page=abc", member, group.getId())), 400, "BAD_REQUEST");
		problem(mvc.perform(authorizedPost(MESSAGES, member, "abc")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"content\":\"hi\"}")), 400, "BAD_REQUEST");
		problem(mvc.perform(authorizedPost(MESSAGES, member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{not-json")), 400, "BAD_REQUEST");

		problem(mvc.perform(authorizedPost(MESSAGES, member, group.getId())
				.contentType(MediaType.TEXT_PLAIN)
				.content("Xin chào")), 415, "UNSUPPORTED_MEDIA_TYPE");
	}

	@Test
	void isolatesMessagesBetweenGroupsAndBlocksOutsiders() throws Exception {
		User outsider = users.save(new User("Người ngoài", "outsider16@example.com", "test"));
		WorkGroup groupB = groups.save(new WorkGroup("Nhóm B #16", null));
		memberships.save(new GroupMember(groupB, outsider, GroupRole.LEADER));

		long msgA = insert(group, leader, "Tin nhóm A", T0);
		long msgB = insert(groupB, outsider, "Tin nhóm B", T0.plusSeconds(30));

		mvc.perform(authorizedGet(MESSAGES, member, group.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].id", contains((int) msgA)));

		mvc.perform(authorizedGet(MESSAGES, outsider, groupB.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].id", contains((int) msgB)));

		// Người ngoài nhóm A và thành viên nhóm A gọi sang nhóm B đều nhận 404
		expectNotFound(outsider, group.getId());
		expectNotFound(member, groupB.getId());
		expectNotFound(member, groupB.getId() + 1000);
	}

	@Test
	void removedMemberIsBlockedButOldMessagesKeepSenderInfo() throws Exception {
		long oldMsgId = insert(group, member, "Tin nhắn trước khi rời nhóm", T0);

		jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?", group.getId(), member.getId());

		expectNotFound(member, group.getId());

		mvc.perform(authorizedGet(MESSAGES, leader, group.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].id").value(oldMsgId))
			.andExpect(jsonPath("$.items[0].sender.id").value(member.getId()))
			.andExpect(jsonPath("$.items[0].sender.fullName").value(member.getFullName()));
	}

	@Test
	void blankQueryReturnsFullHistory() throws Exception {
		long first = insert(group, leader, "Chào cả nhóm", T0);
		long second = insert(group, member, "Nhớ nộp đặc tả đúng hạn", T0.plusSeconds(60));

		mvc.perform(authorizedGet(MESSAGES, member, group.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].id", contains((int) second, (int) first)))
			.andExpect(jsonPath("$.totalItems").value(2));
		expectIds(member, group, "", second, first);
		expectIds(member, group, "   ", second, first);
		expectIds(member, group, "  đặc tả ", second);
	}

	@Test
	void searchMatchesSubstringIgnoringCaseButNotAccents() throws Exception {
		long atStart = insert(group, leader, "đặc tả cần chốt hôm nay", T0);
		long inMiddle = insert(group, member, "Nhớ xem lại đặc tả nhé", T0.plusSeconds(60));
		long atEnd = insert(group, leader, "Đã cập nhật đặc tả", T0.plusSeconds(120));
		long multiline = insert(group, member, "Dòng đầu\nKiểm tra đặc tả\nDòng cuối", T0.plusSeconds(180));
		insert(group, leader, "Gửi báo cáo tuần này", T0.plusSeconds(240));

		expectIds(member, group, "ĐẶC TẢ", multiline, atEnd, inMiddle, atStart);
		expectIds(member, group, "bao cao");
	}

	@Test
	void searchTreatsLikeWildcardsLiterally() throws Exception {
		long percent = insert(group, leader, "Tiến độ 100% rồi", T0);
		long underscore = insert(group, member, "Tên biến user_id", T0.plusSeconds(60));
		long backslash = insert(group, leader, "Đường dẫn C:\\temp", T0.plusSeconds(120));
		insert(group, member, "Tin nhắn bình thường", T0.plusSeconds(180));

		expectIds(member, group, "%", percent);
		expectIds(member, group, "_", underscore);
		expectIds(member, group, "\\", backslash);
	}

	@Test
	void searchPagesMatchesNewestFirst() throws Exception {
		long match1 = insert(group, leader, "Chốt đặc tả v1", T0);
		insert(group, member, "Tin không liên quan 1", T0.plusSeconds(30));
		long tieA = insert(group, leader, "Chốt đặc tả v2", T0.plusSeconds(60));
		long tieB = insert(group, member, "Chốt đặc tả v3", T0.plusSeconds(60));
		insert(group, leader, "Tin không liên quan 2", T0.plusSeconds(90));

		List<Long> seen = new ArrayList<>();
		for (int page = 0; page < 2; page++) {
			String body = mvc
				.perform(authorizedGet(MESSAGES + "?q={q}&page={page}&size=2", member, group.getId(), "đặc tả", page))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(page))
				.andExpect(jsonPath("$.size").value(2))
				.andExpect(jsonPath("$.totalItems").value(3))
				.andExpect(jsonPath("$.totalPages").value(2))
				.andReturn().getResponse().getContentAsString();
			List<Number> ids = JsonPath.read(body, "$.items[*].id");
			ids.forEach(id -> seen.add(id.longValue()));
		}
		assertThat(seen).containsExactly(tieB, tieA, match1);

		mvc.perform(authorizedGet(MESSAGES + "?q={q}&page=2&size=2", member, group.getId(), "đặc tả"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(0)))
			.andExpect(jsonPath("$.totalItems").value(3));

		mvc.perform(authorizedGet(MESSAGES + "?q={q}&page={page}&size=100", member, group.getId(), "đặc tả",
				Integer.MAX_VALUE))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(0)))
			.andExpect(jsonPath("$.totalItems").value(3));
	}

	@Test
	void leaderAndNewMemberFindOldAndRemovedMembersMessages() throws Exception {
		long oldMsgId = insert(group, member, "Bản nháp đặc tả", T0);
		jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?", group.getId(), member.getId());
		User newcomer = users.save(new User("Phạm Đức An", "newcomer37@example.com", "test"));
		memberships.save(new GroupMember(group, newcomer, GroupRole.MEMBER));

		expectIds(leader, group, "đặc tả", oldMsgId);
		expectIds(newcomer, group, "đặc tả", oldMsgId);
	}

	@Test
	void searchStaysInsideGroupForMemberOfBoth() throws Exception {
		WorkGroup groupB = groups.save(new WorkGroup("Nhóm B #37", null));
		memberships.save(new GroupMember(groupB, member, GroupRole.MEMBER));
		long msgA = insert(group, leader, "Họp chốt đặc tả", T0);
		insert(groupB, member, "Họp chốt đặc tả nhóm B", T0.plusSeconds(60));

		expectIds(member, group, "đặc tả", msgA);
	}

	@Test
	void searchBlocksOutsidersAndRemovedMembers() throws Exception {
		insert(group, leader, "Nội dung khớp từ khóa", T0);
		User outsider = users.save(new User("Người ngoài", "outsider37@example.com", "test"));
		User removed = users.save(new User("Cựu thành viên", "removed37@example.com", "test"));
		memberships.save(new GroupMember(group, removed, GroupRole.MEMBER));
		jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?", group.getId(), removed.getId());

		for (String keyword : List.of("khớp", "không khớp")) {
			problem(mvc.perform(authorizedGet(MESSAGES + "?q={q}", outsider, group.getId(), keyword)), 404,
					"NOT_FOUND");
			problem(mvc.perform(authorizedGet(MESSAGES + "?q={q}", removed, group.getId(), keyword)), 404,
					"NOT_FOUND");
			problem(mvc.perform(authorizedGet(MESSAGES + "?q={q}", member, group.getId() + 1000, keyword)), 404,
					"NOT_FOUND");
		}
		problem(get(MESSAGES + "?q={q}", group.getId(), "khớp"), 401, "UNAUTHORIZED");
	}

	@Test
	void rejectsNulInQuery() throws Exception {
		User outsider = users.save(new User("Người ngoài NUL", "outsider-nul37@example.com", "test"));
		for (String bad : List.of("\0abc", "a\0bc", "abc\0", "\0")) {
			invalidParameter(mvc.perform(authorizedGet(MESSAGES + "?q={q}", member, group.getId(), bad)), "q");
		}
		invalidParameter(mvc.perform(authorizedGet(MESSAGES + "?q={q}", outsider, group.getId(), "a\0b")), "q");
	}

	private void expectIds(User actor, WorkGroup target, String q, long... expected) throws Exception {
		List<Integer> ids = new ArrayList<>();
		for (long id : expected) {
			ids.add((int) id);
		}
		mvc.perform(authorizedGet(MESSAGES + "?q={q}", actor, target.getId(), q))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].id").value(ids))
			.andExpect(jsonPath("$.totalItems").value(expected.length));
	}

	private void expectNotFound(User user, Object targetGroupId) throws Exception {
		problem(mvc.perform(authorizedGet(MESSAGES, user, targetGroupId)), 404, "NOT_FOUND");
		long before = countMessages();
		problem(mvc.perform(authorizedPost(MESSAGES, user, targetGroupId)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"content\":\"Không được phép\"}")), 404, "NOT_FOUND");
		assertThat(countMessages()).isEqualTo(before);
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

	private MockHttpServletRequestBuilder authorizedGet(String path, User user, Object... variables) {
		return get(path, variables).header(AUTHORIZATION, "Bearer " + tokens.issueAccessToken(user).getTokenValue());
	}

	private MockHttpServletRequestBuilder authorizedPost(String path, User user, Object... variables) {
		return post(path, variables).header(AUTHORIZATION, "Bearer " + tokens.issueAccessToken(user).getTokenValue());
	}

	private ResultActions problem(RequestBuilder request, int status, String code) throws Exception {
		return problem(mvc.perform(request), status, code);
	}

	private static ResultActions problem(ResultActions result, int status, String code) throws Exception {
		return result.andExpect(status().is(status))
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value(code));
	}

	private static void invalidParameter(ResultActions result, String field) throws Exception {
		problem(result, 400, "VALIDATION_ERROR")
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value(field))
			.andExpect(jsonPath("$.errors[0].message").isNotEmpty());
	}

	private static String jsonContent(String content) {
		String escaped = content
			.replace("\\", "\\\\")
			.replace("\"", "\\\"")
			.replace("\n", "\\n")
			.replace("\r", "\\r")
			.replace("\t", "\\t");
		return "{\"content\":\"" + escaped + "\"}";
	}

}
