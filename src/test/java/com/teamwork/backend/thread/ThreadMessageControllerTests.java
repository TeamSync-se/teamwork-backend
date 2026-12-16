package com.teamwork.backend.thread;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.task.Task;
import com.teamwork.backend.task.TaskRepository;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ThreadMessageControllerTests {

	private static final String THREAD_MESSAGES = "/api/groups/{groupId}/thread-messages";
	private static final Instant T0 = Instant.parse("2026-12-01T08:00:00Z");

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired JsonMapper jsonMapper;
	@Autowired JwtTokenService tokens;
	@Autowired WorkGroupRepository groups;
	@Autowired GroupMemberRepository memberships;
	@Autowired UserRepository users;
	@Autowired TaskRepository tasks;
	@Autowired ThreadMessageRepository threadMessages;

	private WorkGroup group;
	private WorkGroup otherGroup;
	private User leader;
	private User member;
	private User outsider;
	private Long resourceId;
	private Long otherResourceId;
	private Long taskId;
	private Long otherGroupResourceId;
	private Long otherGroupTaskId;

	@BeforeEach
	void setUp() {
		group = groups.save(new WorkGroup("Nhóm #24", null));
		otherGroup = groups.save(new WorkGroup("Nhóm khác #24", null));
		leader = users.save(new User("Trần Hoàng Nam", "leader24@example.com", "test"));
		member = users.save(new User("Lê Thị Mai", "member24@example.com", "test"));
		outsider = users.save(new User("Người ngoài", "outsider24@example.com", "test"));
		memberships.save(new GroupMember(group, leader, GroupRole.LEADER));
		memberships.save(new GroupMember(group, member, GroupRole.MEMBER));
		memberships.save(new GroupMember(otherGroup, outsider, GroupRole.LEADER));

		resourceId = insertResource(group.getId(), leader.getId(), "tai-lieu-a.pdf");
		otherResourceId = insertResource(group.getId(), leader.getId(), "tai-lieu-b.pdf");
		taskId = tasks.save(new Task(group.getId(), "Nhiệm vụ A", null, LocalDate.of(2026, 12, 25), member.getId(),
				leader.getId(), T0))
			.getId();
		otherGroupResourceId = insertResource(otherGroup.getId(), outsider.getId(), "tai-lieu-nhom-khac.pdf");
		otherGroupTaskId = tasks.save(new Task(otherGroup.getId(), "Nhiệm vụ nhóm khác", null,
				LocalDate.of(2026, 12, 25), outsider.getId(), outsider.getId(), T0))
			.getId();
	}

	@AfterEach
	void cleanDatabase() {
		threadMessages.deleteAllInBatch();
		jdbc.update("DELETE FROM resources");
		tasks.deleteAllInBatch();
		memberships.deleteAllInBatch();
		groups.deleteAllInBatch();
		users.deleteAllInBatch();
	}

	@ParameterizedTest
	@EnumSource(GroupRole.class)
	void leaderAndMemberCanPostStrippedMultilineToResourceAndTask(GroupRole role) throws Exception {
		User actor = role == GroupRole.LEADER ? leader : member;
		ThreadTargetType type = role == GroupRole.LEADER ? ThreadTargetType.RESOURCE : ThreadTargetType.TASK;
		Long targetId = type == ThreadTargetType.RESOURCE ? resourceId : taskId;
		String rawContent = "  \n Mình đã xem.\nCần bổ sung trạng thái lỗi \t ";
		String expectedContent = "Mình đã xem.\nCần bổ sung trạng thái lỗi";

		String bodyWithSpoofedSender = this.jsonMapper.writeValueAsString(Map.of(
				"targetType", type.name(),
				"targetId", targetId,
				"content", rawContent,
				"senderId", outsider.getId()));

		String body = mvc.perform(authorizedPost(actor, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(bodyWithSpoofedSender))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.groupId").value(group.getId()))
			.andExpect(jsonPath("$.targetType").value(type.name()))
			.andExpect(jsonPath("$.targetId").value(targetId))
			.andExpect(jsonPath("$.content").value(expectedContent))
			.andExpect(jsonPath("$.sender.id").value(actor.getId()))
			.andExpect(jsonPath("$.sender.fullName").value(actor.getFullName()))
			.andExpect(jsonPath("$.createdAt").isNotEmpty())
			.andReturn().getResponse().getContentAsString();

		String createdAt = JsonPath.read(body, "$.createdAt");
		assertThat(createdAt).endsWith("Z");

		Long savedId = ((Number) JsonPath.read(body, "$.id")).longValue();
		Map<String, Object> row = jdbc.queryForMap(
				"SELECT group_id, target_type, target_id, sender_id, content FROM thread_messages WHERE id = ?",
				savedId);
		assertThat(row.get("group_id")).isEqualTo(group.getId());
		assertThat(row.get("target_type")).isEqualTo(type.name());
		assertThat(row.get("target_id")).isEqualTo(targetId);
		assertThat(row.get("sender_id")).isEqualTo(actor.getId());
		assertThat(row.get("content")).isEqualTo(expectedContent);
	}

	@Test
	void postAcceptsExact2000CharsEvenWithOuterWhitespaceAndRejectsOver2000() throws Exception {
		String exact2000 = "a".repeat(2000);
		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonBody("RESOURCE", resourceId, exact2000)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.content").value(exact2000));

		String padded2000 = "  \n" + exact2000 + "\t ";
		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonBody("RESOURCE", resourceId, padded2000)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.content").value(exact2000));

		String exact1000Emoji = "😀".repeat(1000);
		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonBody("RESOURCE", resourceId, exact1000Emoji)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.content").value(exact1000Emoji));

		long countBeforeInvalid = threadMessages.count();

		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonBody("RESOURCE", resourceId, "a".repeat(2001))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[?(@.field == 'content')]").isNotEmpty());
		assertThat(threadMessages.count()).isEqualTo(countBeforeInvalid);

		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonBody("RESOURCE", resourceId, "a".repeat(1999) + "😀")))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[?(@.field == 'content')]").isNotEmpty());
		assertThat(threadMessages.count()).isEqualTo(countBeforeInvalid);
	}

	@Test
	void postRejectsBlankMissingAndInvalidBodyWithExpectedCodes() throws Exception {
		long countBefore = threadMessages.count();

		for (String invalid : List.of("", "   \n\t ")) {
			mvc.perform(authorizedPost(member, group.getId())
					.contentType(MediaType.APPLICATION_JSON)
					.content(jsonBody("RESOURCE", resourceId, invalid)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.errors[0].field").value("content"))
				.andExpect(jsonPath("$.errors[0].message").value("Phản hồi không được để trống"));
		}

		// Thiếu tất cả các trường bắt buộc
		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors", hasSize(3)));

		// Thiếu riêng content trong body target hợp lệ
		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(this.jsonMapper.writeValueAsString(Map.of(
						"targetType", "RESOURCE",
						"targetId", resourceId))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("content"))
			.andExpect(jsonPath("$.errors[0].message").value("Phản hồi không được để trống"));

		// Các trường null
		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"targetType\":null,\"targetId\":null,\"content\":null}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors", hasSize(3)));

		// targetId <= 0
		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonBody("RESOURCE", 0L, "Nội dung")))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[0].field").value("targetId"));

		// JSON hỏng, enum sai và sai kiểu targetId -> BAD_REQUEST không có errors
		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{bad-json"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonBody("resource", resourceId, "Sai hoa thường")))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"targetType\":\"RESOURCE\",\"targetId\":\"abc\",\"content\":\"Sai kiểu\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// Thiếu / sai Content-Type -> 415
		mvc.perform(authorizedPost(member, group.getId())
				.content(jsonBody("RESOURCE", resourceId, "Thiếu content-type")))
			.andExpect(status().isUnsupportedMediaType())
			.andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));

		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.TEXT_PLAIN)
				.content(jsonBody("RESOURCE", resourceId, "Sai content-type")))
			.andExpect(status().isUnsupportedMediaType())
			.andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));

		assertThat(threadMessages.count()).isEqualTo(countBefore);
	}

	@Test
	void listSeparatesThreadsOrdersNewestFirstWithIdTieBreakerAndHandlesEmptyAndOutOfRange() throws Exception {
		// Tạo cùng id đối tượng khác loại (tách biệt hẳn sequence hiện tại, không dùng ON CONFLICT)
		long sameId = Math.max(Math.max(resourceId, otherResourceId), Math.max(taskId, otherGroupResourceId)) + 1000;
		jdbc.update("""
				INSERT INTO resources (id, group_id, uploader_id, file_name, content_type, size_bytes, storage_key)
				VALUES (?, ?, ?, 'res-same.pdf', 'application/pdf', 100, ?)
				""", sameId, group.getId(), leader.getId(), "res-same-" + UUID.randomUUID());
		jdbc.update("""
				INSERT INTO tasks (id, group_id, title, due_date, status, assignee_id, creator_id, created_at, updated_at)
				VALUES (?, ?, 'Task same', '2026-12-25', 'TODO', ?, ?, NOW(), NOW())
				""", sameId, group.getId(), member.getId(), leader.getId());

		// Empty thread = 200 [], mặc định page=0, size=20
		mvc.perform(authorizedGet(member, group.getId())
				.param("targetType", "RESOURCE")
				.param("targetId", String.valueOf(sameId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(0)))
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(20))
			.andExpect(jsonPath("$.totalItems").value(0))
			.andExpect(jsonPath("$.totalPages").value(0));

		long r1 = insertMessage(group.getId(), ThreadTargetType.RESOURCE, sameId, leader, "R1", T0);
		long r2 = insertMessage(group.getId(), ThreadTargetType.RESOURCE, sameId, member, "R2", T0.plusSeconds(60));
		long r3 = insertMessage(group.getId(), ThreadTargetType.RESOURCE, sameId, leader, "R3", T0.plusSeconds(60));
		long tSame = insertMessage(group.getId(), ThreadTargetType.TASK, sameId, member, "Task cùng id",
				T0.plusSeconds(120));
		insertMessage(group.getId(), ThreadTargetType.RESOURCE, otherResourceId, member, "Resource khác id",
				T0.plusSeconds(120));

		// Trang 0 size 2 -> [r3, r2], totalItems = 3 (chỉ tính RESOURCE id=sameId)
		mvc.perform(authorizedGet(member, group.getId())
				.param("targetType", "RESOURCE")
				.param("targetId", String.valueOf(sameId))
				.param("page", "0")
				.param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].id", contains((int) r3, (int) r2)))
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(2))
			.andExpect(jsonPath("$.totalItems").value(3))
			.andExpect(jsonPath("$.totalPages").value(2));

		// Trang 1 size 2 -> [r1]
		mvc.perform(authorizedGet(member, group.getId())
				.param("targetType", "RESOURCE")
				.param("targetId", String.valueOf(sameId))
				.param("page", "1")
				.param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].id", contains((int) r1)))
			.andExpect(jsonPath("$.page").value(1))
			.andExpect(jsonPath("$.size").value(2))
			.andExpect(jsonPath("$.totalItems").value(3))
			.andExpect(jsonPath("$.totalPages").value(2));

		// Chiều ngược: GET TASK cùng id chỉ trả phản hồi của TASK (RESOURCE không lẫn vào)
		mvc.perform(authorizedGet(member, group.getId())
				.param("targetType", "TASK")
				.param("targetId", String.valueOf(sameId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].id", contains((int) tSame)))
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(20))
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.totalPages").value(1));

		// Trang vượt quá -> [] nhưng giữ totalItems
		mvc.perform(authorizedGet(member, group.getId())
				.param("targetType", "RESOURCE")
				.param("targetId", String.valueOf(sameId))
				.param("page", "5")
				.param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(0)))
			.andExpect(jsonPath("$.page").value(5))
			.andExpect(jsonPath("$.size").value(2))
			.andExpect(jsonPath("$.totalItems").value(3))
			.andExpect(jsonPath("$.totalPages").value(2));

		// Offset vượt Integer.MAX_VALUE -> [] nhưng giữ đúng totalItems và totalPages
		mvc.perform(authorizedGet(member, group.getId())
				.param("targetType", "RESOURCE")
				.param("targetId", String.valueOf(sameId))
				.param("page", "200000000")
				.param("size", "20"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(0)))
			.andExpect(jsonPath("$.page").value(200000000))
			.andExpect(jsonPath("$.size").value(20))
			.andExpect(jsonPath("$.totalItems").value(3))
			.andExpect(jsonPath("$.totalPages").value(1));
	}

	@ParameterizedTest
	@CsvSource({
			"0, 0, size",
			"0, -1, size",
			"-1, 20, page",
			"0, 101, size"
	})
	void listRejectsOutOfRangePagingParamsWithValidationError(String page, String size, String expectedField)
			throws Exception {
		mvc.perform(authorizedGet(member, group.getId())
				.param("targetType", "RESOURCE")
				.param("targetId", String.valueOf(resourceId))
				.param("page", page)
				.param("size", size))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[?(@.field == '" + expectedField + "')]").isNotEmpty());
	}

	@ParameterizedTest
	@MethodSource("badGetQueryParams")
	void listRejectsMalformedOrMissingQueryParamsWithBadRequest(Map<String, String> params) throws Exception {
		MockHttpServletRequestBuilder request = authorizedGet(member, group.getId());
		params.forEach(request::param);
		mvc.perform(request)
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	private static Stream<Arguments> badGetQueryParams() {
		return Stream.of(
				Arguments.of(Map.of()),
				Arguments.of(Map.of("targetType", "RESOURCE")),
				Arguments.of(Map.of("targetType", "TASK_WRONG", "targetId", "1")),
				Arguments.of(Map.of("targetType", "RESOURCE", "targetId", "abc")),
				Arguments.of(Map.of("targetType", "RESOURCE", "targetId", "1", "page", "abc")));
	}

	@ParameterizedTest
	@MethodSource("notFoundTargets")
	void getAndPostRejectNonMemberCrossGroupAndMissingTargetWithNotFound(String actorKey, String targetType,
			String targetKey) throws Exception {
		User actor = "outsider".equals(actorKey) ? outsider : member;
		Long targetId = switch (targetKey) {
			case "resource" -> resourceId;
			case "task" -> taskId;
			case "otherResource" -> otherGroupResourceId;
			case "otherTask" -> otherGroupTaskId;
			default -> 999999999L;
		};

		mvc.perform(authorizedGet(actor, group.getId())
				.param("targetType", targetType)
				.param("targetId", String.valueOf(targetId)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		mvc.perform(authorizedPost(actor, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonBody(targetType, targetId, "Không được phép")))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	private static Stream<Arguments> notFoundTargets() {
		return Stream.of(
				Arguments.of("outsider", "RESOURCE", "resource"),
				Arguments.of("outsider", "TASK", "task"),
				Arguments.of("member", "RESOURCE", "otherResource"),
				Arguments.of("member", "TASK", "otherTask"),
				Arguments.of("member", "RESOURCE", "missing"),
				Arguments.of("member", "TASK", "missing"));
	}

	@Test
	void enforcesStatusPrecedence401Before400Before404AndPreservesRemovedMemberHistory() throws Exception {
		// 401 trước 400: không token / sai token trên cả GET và POST
		mvc.perform(get(THREAD_MESSAGES, group.getId())
				.param("targetType", "RESOURCE")
				.param("targetId", "0")
				.param("page", "-1"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		mvc.perform(post(THREAD_MESSAGES, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{}"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		mvc.perform(get(THREAD_MESSAGES, group.getId())
				.header(AUTHORIZATION, "Bearer invalid.jwt.token")
				.param("targetType", "RESOURCE")
				.param("targetId", String.valueOf(resourceId)))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		mvc.perform(post(THREAD_MESSAGES, group.getId())
				.header(AUTHORIZATION, "Bearer invalid.jwt.token")
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonBody("RESOURCE", resourceId, "Token sai")))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		// 400 trước 404 (outsider nhưng query sai -> 400 VALIDATION_ERROR)
		mvc.perform(authorizedGet(outsider, group.getId())
				.param("targetType", "RESOURCE")
				.param("targetId", "0")
				.param("page", "-1")
				.param("size", "101"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors", hasSize(3)));

		// Thành viên gửi phản hồi rồi bị loại -> bị chặn xem/gửi nhưng lịch sử vẫn còn
		long msgId = insertMessage(group.getId(), ThreadTargetType.RESOURCE, resourceId, member, "Tin trước khi bị loại",
				T0);
		jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?", group.getId(), member.getId());

		mvc.perform(authorizedGet(member, group.getId())
				.param("targetType", "RESOURCE")
				.param("targetId", String.valueOf(resourceId)))
			.andExpect(status().isNotFound());

		mvc.perform(authorizedPost(member, group.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonBody("RESOURCE", resourceId, "Không được gửi nữa")))
			.andExpect(status().isNotFound());

		mvc.perform(authorizedGet(leader, group.getId())
				.param("targetType", "RESOURCE")
				.param("targetId", String.valueOf(resourceId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].id").value(msgId))
			.andExpect(jsonPath("$.items[0].sender.id").value(member.getId()))
			.andExpect(jsonPath("$.items[0].sender.fullName").value(member.getFullName()));
	}

	private MockHttpServletRequestBuilder authorizedPost(User actor, Long groupId) {
		return post(THREAD_MESSAGES, groupId)
			.header(AUTHORIZATION, "Bearer " + tokens.issueAccessToken(actor).getTokenValue());
	}

	private MockHttpServletRequestBuilder authorizedGet(User actor, Long groupId) {
		return get(THREAD_MESSAGES, groupId)
			.header(AUTHORIZATION, "Bearer " + tokens.issueAccessToken(actor).getTokenValue());
	}

	private String jsonBody(String targetType, Long targetId, String content) {
		return this.jsonMapper.writeValueAsString(Map.of(
				"targetType", targetType,
				"targetId", targetId,
				"content", content));
	}

	private long insertResource(Long groupId, Long uploaderId, String fileName) {
		return jdbc.queryForObject("""
				INSERT INTO resources (group_id, uploader_id, file_name, content_type, size_bytes, storage_key)
				VALUES (?, ?, ?, 'application/pdf', 128, ?)
				RETURNING id
				""", Long.class, groupId, uploaderId, fileName, "test/" + UUID.randomUUID());
	}

	private long insertMessage(Long groupId, ThreadTargetType targetType, Long targetId, User sender, String content,
			Instant createdAt) {
		return jdbc.queryForObject("""
				INSERT INTO thread_messages (group_id, target_type, target_id, sender_id, content, created_at)
				VALUES (?, ?, ?, ?, ?, ?)
				RETURNING id
				""", Long.class, groupId, targetType.name(), targetId, sender.getId(), content,
				Timestamp.from(createdAt));
	}

}
