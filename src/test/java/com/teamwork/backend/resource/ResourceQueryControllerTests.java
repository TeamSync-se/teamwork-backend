package com.teamwork.backend.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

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
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import software.amazon.awssdk.services.s3.S3Client;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ResourceQueryControllerTests {

	private static final String LIST = "/api/groups/{groupId}/resources";
	private static final String DETAIL = LIST + "/{resourceId}";
	private static final String DOWNLOAD = DETAIL + "/download-url";
	private static final String PREVIEW = DETAIL + "/preview-url";
	private static final Instant T0 = Instant.parse("2026-12-01T08:00:00Z");
	private static final DateTimeFormatter AMZ_DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired JwtTokenService tokens;
	@Autowired WorkGroupRepository groups;
	@Autowired GroupMemberRepository memberships;
	@Autowired UserRepository users;
	@Autowired ResourceRepository resources;
	// Cùng bộ bean giả với ResourceControllerTests để hai lớp dùng chung một ApplicationContext.
	@MockitoBean S3Client r2;

	private WorkGroup group;
	private User leader;
	private User member;

	@BeforeEach
	void setUp() {
		group = groups.save(new WorkGroup("Nhóm #19", null));
		leader = users.save(new User("Trần Hoàng Nam", "leader19@example.com", "test"));
		member = users.save(new User("Lê Thị Mai", "member19@example.com", "test"));
		memberships.save(new GroupMember(group, leader, GroupRole.LEADER));
		memberships.save(new GroupMember(group, member, GroupRole.MEMBER));
	}

	@AfterEach
	void cleanDatabase() {
		resources.deleteAllInBatch();
		memberships.deleteAllInBatch();
		groups.deleteAllInBatch();
		users.deleteAllInBatch();
	}

	@ParameterizedTest
	@EnumSource(GroupRole.class)
	void everyMemberListsAllResourcesNewestFirst(GroupRole role) throws Exception {
		User actor = role == GroupRole.LEADER ? leader : member;
		long older = insert(group, leader, "DacTaYeuCau.pdf", T0);
		long newer = insert(group, member, "SoDoUseCase.png", T0.plusSeconds(60));

		call(LIST, actor, group.getId()).andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].id", contains((int) newer, (int) older)))
			.andExpect(jsonPath("$.items[1].fileName").value("DacTaYeuCau.pdf"))
			.andExpect(jsonPath("$.items[1].description").value("Mô tả của DacTaYeuCau.pdf"))
			.andExpect(jsonPath("$.items[1].contentType").value("application/pdf"))
			.andExpect(jsonPath("$.items[1].sizeBytes").value(4823450))
			.andExpect(jsonPath("$.items[1].uploader.id").value(leader.getId()))
			.andExpect(jsonPath("$.items[1].uploader.fullName").value("Trần Hoàng Nam"))
			.andExpect(jsonPath("$.items[1].createdAt").value("2026-12-01T08:00:00Z"))
			.andExpect(jsonPath("$.items[0].uploader.id").value(member.getId()))
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(20))
			.andExpect(jsonPath("$.totalItems").value(2))
			.andExpect(jsonPath("$.totalPages").value(1))
			.andExpect(jsonPath("$..storageKey").doesNotExist())
			.andExpect(content().string(not(containsString(storageKey(older)))));
	}

	@Test
	void pagesInStableOrderWhenTimestampsTie() throws Exception {
		long first = insert(group, leader, "a.pdf", T0);
		long tieA = insert(group, leader, "b.pdf", T0.plusSeconds(60));
		long tieB = insert(group, member, "c.pdf", T0.plusSeconds(60));
		long tieC = insert(group, leader, "d.pdf", T0.plusSeconds(60));
		long last = insert(group, member, "e.pdf", T0.plusSeconds(120));

		List<Long> seen = new ArrayList<>();
		for (int page = 0; page < 3; page++) {
			String body = call(LIST + "?page={page}&size=2", member, group.getId(), page).andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(page))
				.andExpect(jsonPath("$.size").value(2))
				.andExpect(jsonPath("$.totalItems").value(5))
				.andExpect(jsonPath("$.totalPages").value(3))
				.andReturn().getResponse().getContentAsString();
			List<Number> ids = JsonPath.read(body, "$.items[*].id");
			ids.forEach(id -> seen.add(id.longValue()));
		}
		assertThat(seen).containsExactly(last, tieC, tieB, tieA, first);

		call(LIST + "?page=3&size=2", member, group.getId()).andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(0))).andExpect(jsonPath("$.totalItems").value(5));
		// Vị trí bắt đầu vượt kiểu int: vẫn trả trang rỗng thay vì lỗi 500.
		call(LIST + "?page={page}&size=100", member, group.getId(), Integer.MAX_VALUE).andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(0)))
			.andExpect(jsonPath("$.page").value(Integer.MAX_VALUE))
			.andExpect(jsonPath("$.totalItems").value(5))
			.andExpect(jsonPath("$.totalPages").value(1));
	}

	@Test
	void rejectsPageAndSizeOutsideLimits() throws Exception {
		invalidParameter(call(LIST + "?page=-1", member, group.getId()), "page");
		invalidParameter(call(LIST + "?size=0", member, group.getId()), "size");
		invalidParameter(call(LIST + "?size=101", member, group.getId()), "size");
		problem(call(LIST + "?page=abc", member, group.getId()), 400, "BAD_REQUEST");
		problem(call(LIST + "?size=1.5", member, group.getId()), 400, "BAD_REQUEST");
		call(LIST + "?size=100", member, group.getId()).andExpect(status().isOk())
			.andExpect(jsonPath("$.size").value(100));
		call(LIST + "?size=1", member, group.getId()).andExpect(status().isOk())
			.andExpect(jsonPath("$.size").value(1));
	}

	@Test
	void filtersByFileNameIgnoringCaseAfterTrimming() throws Exception {
		long report = insert(group, leader, "Báo cáo tiến độ.docx", T0);
		long underscore = insert(group, member, "BAO_CAO.pdf", T0.plusSeconds(60));
		long useCase = insert(group, member, "SoDoUseCase.png", T0.plusSeconds(120));
		long percent = insert(group, leader, "Hoàn thành 100%.zip", T0.plusSeconds(180));

		expectIds("  BÁO cáo ", report);
		expectIds("sodouse", useCase);
		expectIds("_", underscore);
		expectIds("%", percent);
		expectIds("   ", percent, useCase, underscore, report);
		expectIds("không có tệp này");
		call(LIST + "?q=cao&size=1", member, group.getId()).andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1)).andExpect(jsonPath("$.totalPages").value(1));
	}

	@Test
	void groupWithoutResourcesReturnsEmptyPage() throws Exception {
		call(LIST, member, group.getId()).andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(0)))
			.andExpect(jsonPath("$.totalItems").value(0))
			.andExpect(jsonPath("$.totalPages").value(0));
	}

	@Test
	void returnsResourceDetail() throws Exception {
		long id = insert(group, leader, "DacTaYeuCau.pdf", T0);

		call(DETAIL, member, group.getId(), id).andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(id))
			.andExpect(jsonPath("$.fileName").value("DacTaYeuCau.pdf"))
			.andExpect(jsonPath("$.description").value("Mô tả của DacTaYeuCau.pdf"))
			.andExpect(jsonPath("$.contentType").value("application/pdf"))
			.andExpect(jsonPath("$.sizeBytes").value(4823450))
			.andExpect(jsonPath("$.uploader.id").value(leader.getId()))
			.andExpect(jsonPath("$.uploader.fullName").value("Trần Hoàng Nam"))
			.andExpect(jsonPath("$.createdAt").value("2026-12-01T08:00:00Z"))
			.andExpect(jsonPath("$.storageKey").doesNotExist())
			.andExpect(content().string(not(containsString(storageKey(id)))));
	}

	@ParameterizedTest
	@EnumSource(GroupRole.class)
	void signsFiveMinuteUrlForStoredObjectWithOriginalFileName(GroupRole role) throws Exception {
		User actor = role == GroupRole.LEADER ? leader : member;
		User uploader = role == GroupRole.LEADER ? member : leader;
		long id = insert(group, uploader, "Báo cáo nhóm 04.pdf", T0);
		Instant before = Instant.now();

		String body = call(DOWNLOAD, actor, group.getId(), id).andExpect(status().isOk())
			.andExpect(jsonPath("$.storageKey").doesNotExist())
			.andReturn().getResponse().getContentAsString();

		Map<String, Object> response = JsonPath.read(body, "$");
		assertThat(response).containsOnlyKeys("url", "expiresAt");
		URI url = URI.create((String) response.get("url"));
		assertThat(url.getScheme()).isEqualTo("https");
		assertThat(url.getHost()).isEqualTo("test-account.r2.cloudflarestorage.com");
		assertThat(url.getPath()).isEqualTo("/test-bucket/" + storageKey(id));
		Map<String, String> query = queryOf(url);
		assertThat(query).containsEntry("X-Amz-Expires", "300").containsKey("X-Amz-Signature")
			.doesNotContainKey("response-content-type");
		ContentDisposition disposition = ContentDisposition.parse(query.get("response-content-disposition"));
		assertThat(disposition.isAttachment()).isTrue();
		assertThat(disposition.getFilename()).isEqualTo("Báo cáo nhóm 04.pdf");

		Instant signedAt = LocalDateTime.parse(query.get("X-Amz-Date"), AMZ_DATE).toInstant(ZoneOffset.UTC);
		assertThat(signedAt).isBetween(before.minusSeconds(1), Instant.now());
		assertThat(Instant.parse((String) response.get("expiresAt"))).isEqualTo(signedAt.plusSeconds(300));
		// Ký URL không gọi tới R2.
		verifyNoInteractions(r2);
	}

	@ParameterizedTest
	@MethodSource("previewableTypes")
	void signsInlinePreviewUrlForSupportedTypes(GroupRole role, String fileName, String contentType) throws Exception {
		User actor = role == GroupRole.LEADER ? leader : member;
		User uploader = role == GroupRole.LEADER ? member : leader;
		long id = insert(group, uploader, fileName, contentType, T0);
		Instant before = Instant.now();

		String body = call(PREVIEW + "?contentType=text/html", actor, group.getId(), id).andExpect(status().isOk())
			.andExpect(jsonPath("$.storageKey").doesNotExist())
			.andReturn().getResponse().getContentAsString();

		Map<String, Object> response = JsonPath.read(body, "$");
		assertThat(response).containsOnlyKeys("url", "expiresAt");
		URI url = URI.create((String) response.get("url"));
		assertThat(url.getScheme()).isEqualTo("https");
		assertThat(url.getHost()).isEqualTo("test-account.r2.cloudflarestorage.com");
		assertThat(url.getPath()).isEqualTo("/test-bucket/" + storageKey(id));
		Map<String, String> query = queryOf(url);
		assertThat(query).containsEntry("X-Amz-Expires", "300").containsKey("X-Amz-Signature")
			.containsEntry("response-content-type", contentType);
		ContentDisposition disposition = ContentDisposition.parse(query.get("response-content-disposition"));
		assertThat(disposition.isInline()).isTrue();
		assertThat(disposition.getFilename()).isEqualTo(fileName);

		Instant signedAt = LocalDateTime.parse(query.get("X-Amz-Date"), AMZ_DATE).toInstant(ZoneOffset.UTC);
		assertThat(signedAt).isBetween(before.minusSeconds(1), Instant.now());
		assertThat(Instant.parse((String) response.get("expiresAt"))).isEqualTo(signedAt.plusSeconds(300));
		verifyNoInteractions(r2);
	}

	static Stream<Arguments> previewableTypes() {
		return Stream.of(GroupRole.values())
			.flatMap(role -> Stream.of(
					Arguments.of(role, "Báo cáo nhóm 04.png", "image/png"),
					Arguments.of(role, "Báo cáo nhóm 04.jpg", "image/jpeg"),
					Arguments.of(role, "Báo cáo nhóm 04.pdf", "application/pdf")));
	}

	@Test
	void rejectsPreviewOfUnsupportedTypes() throws Exception {
		for (Map.Entry<String, String> unsupported : Map.of(
				"tai-lieu.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
				"giao-dien.fig", "application/octet-stream",
				"ma-nguon.zip", "application/zip").entrySet()) {
			long id = insert(group, leader, unsupported.getKey(), unsupported.getValue(), T0);
			problem(call(PREVIEW, member, group.getId(), id), 400, "PREVIEW_NOT_SUPPORTED")
				.andExpect(jsonPath("$.detail").value("Chỉ xem trước được ảnh PNG, JPG và tệp PDF"))
				.andExpect(jsonPath("$.errors").doesNotExist());
		}
	}

	@Test
	void unsupportedTypeIsNotRevealedToOutsiders() throws Exception {
		long zipInGroup = insert(group, leader, "ma-nguon.zip", "application/zip", T0);
		User outsider = users.save(new User("Người ngoài", "outsider-preview@example.com", "test"));
		WorkGroup other = groups.save(new WorkGroup("Nhóm khác", null));
		memberships.save(new GroupMember(other, outsider, GroupRole.LEADER));
		long zipInOther = insert(other, outsider, "khac.zip", "application/zip", T0);

		problem(call(PREVIEW, outsider, group.getId(), zipInGroup), 404, "NOT_FOUND")
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
		problem(call(PREVIEW, member, group.getId(), zipInOther), 404, "NOT_FOUND")
			.andExpect(jsonPath("$.detail").value("Không tìm thấy tài nguyên"));
	}

	@Test
	void unknownOrForeignResourceIsNotFound() throws Exception {
		WorkGroup other = groups.save(new WorkGroup("Nhóm khác", null));
		memberships.save(new GroupMember(other, leader, GroupRole.LEADER));
		long foreign = insert(other, leader, "nhom-khac.pdf", T0);
		long missing = foreign + 1000;

		for (String path : List.of(DETAIL, DOWNLOAD, PREVIEW)) {
			for (long resourceId : new long[] { foreign, missing }) {
				problem(call(path, leader, group.getId(), resourceId), 404, "NOT_FOUND")
					.andExpect(jsonPath("$.detail").value("Không tìm thấy tài nguyên"));
			}
		}
	}

	@Test
	void outsidersAndMembersOfOtherGroupsAreBlocked() throws Exception {
		long id = insert(group, leader, "a.pdf", T0);
		User outsider = users.save(new User("Người ngoài", "outsider19@example.com", "test"));
		WorkGroup other = groups.save(new WorkGroup("Nhóm khác", null));
		memberships.save(new GroupMember(other, outsider, GroupRole.LEADER));
		long foreign = insert(other, outsider, "b.pdf", T0);

		// Người ngoài nhóm gọi vào nhóm của mình; thành viên nhóm này gọi vào nhóm khác.
		expectGroupNotFound(outsider, group.getId(), id);
		expectGroupNotFound(member, other.getId(), foreign);
		expectGroupNotFound(member, other.getId() + 1000, id);
	}

	@Test
	void removedMemberIsBlockedOnNextCall() throws Exception {
		long id = insert(group, leader, "a.pdf", T0);
		call(LIST, member, group.getId()).andExpect(status().isOk());
		call(DETAIL, member, group.getId(), id).andExpect(status().isOk());
		call(DOWNLOAD, member, group.getId(), id).andExpect(status().isOk());
		call(PREVIEW, member, group.getId(), id).andExpect(status().isOk());

		jdbc.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?", group.getId(), member.getId());

		expectGroupNotFound(member, group.getId(), id);
	}

	@Test
	void requiresAuthenticationAndNumericIds() throws Exception {
		long id = insert(group, leader, "a.pdf", T0);
		problem(get(LIST, group.getId()), 401, "UNAUTHORIZED");
		problem(get(DETAIL, group.getId(), id), 401, "UNAUTHORIZED");
		problem(get(DOWNLOAD, group.getId(), id), 401, "UNAUTHORIZED");
		problem(get(PREVIEW, group.getId(), id), 401, "UNAUTHORIZED");
		problem(call(LIST, member, "abc"), 400, "BAD_REQUEST");
		problem(call(DETAIL, member, "abc", id), 400, "BAD_REQUEST");
		problem(call(DETAIL, member, group.getId(), "abc"), 400, "BAD_REQUEST");
		problem(call(DOWNLOAD, member, "abc", id), 400, "BAD_REQUEST");
		problem(call(DOWNLOAD, member, group.getId(), "abc"), 400, "BAD_REQUEST");
		problem(call(PREVIEW, member, "abc", id), 400, "BAD_REQUEST");
		problem(call(PREVIEW, member, group.getId(), "abc"), 400, "BAD_REQUEST");
	}

	@Test
	void rejectsNulInQuery() throws Exception {
		User outsider = users.save(new User("Người ngoài NUL", "outsider-nul19@example.com", "test"));
		for (String bad : List.of("\0abc", "a\0bc", "abc\0", "\0")) {
			invalidParameter(call(LIST + "?q={q}", member, group.getId(), bad), "q");
		}
		invalidParameter(call(LIST + "?q={q}", outsider, group.getId(), "a\0b"), "q");
	}

	private long insert(WorkGroup owner, User uploader, String fileName, Instant createdAt) {
		return insert(owner, uploader, fileName, "application/pdf", createdAt);
	}

	private long insert(WorkGroup owner, User uploader, String fileName, String contentType, Instant createdAt) {
		Long id = jdbc.queryForObject("""
				INSERT INTO resources (group_id, uploader_id, file_name, description, content_type, size_bytes,
					storage_key, created_at)
				VALUES (?, ?, ?, ?, ?, 4823450, gen_random_uuid()::text, ?)
				RETURNING id""", Long.class, owner.getId(), uploader.getId(), fileName, "Mô tả của " + fileName,
				contentType, Timestamp.from(createdAt));
		return id;
	}

	private String storageKey(long id) {
		return jdbc.queryForObject("SELECT storage_key FROM resources WHERE id = ?", String.class, id);
	}

	private ResultActions call(String path, User user, Object... variables) throws Exception {
		return mvc.perform(authorized(path, user, variables));
	}

	private MockHttpServletRequestBuilder authorized(String path, User user, Object... variables) {
		return get(path, variables).header(AUTHORIZATION, "Bearer " + tokens.issueAccessToken(user).getTokenValue());
	}

	private void expectIds(String q, long... expected) throws Exception {
		List<Integer> ids = new ArrayList<>();
		for (long id : expected) {
			ids.add((int) id);
		}
		call(LIST + "?q={q}", member, group.getId(), q).andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].id").value(ids))
			.andExpect(jsonPath("$.totalItems").value(expected.length));
	}

	private void expectGroupNotFound(User user, Object groupId, long resourceId) throws Exception {
		for (RequestBuilder request : List.of(authorized(LIST, user, groupId),
				authorized(DETAIL, user, groupId, resourceId), authorized(DOWNLOAD, user, groupId, resourceId),
				authorized(PREVIEW, user, groupId, resourceId))) {
			problem(request, 404, "NOT_FOUND").andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
		}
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
		problem(result, 400, "VALIDATION_ERROR").andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value(field))
			.andExpect(jsonPath("$.errors[0].message").isNotEmpty());
	}

	private static Map<String, String> queryOf(URI url) {
		Map<String, String> query = new HashMap<>();
		for (String pair : url.getRawQuery().split("&")) {
			int equals = pair.indexOf('=');
			query.put(URLDecoder.decode(pair.substring(0, equals), StandardCharsets.UTF_8),
					URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8));
		}
		return query;
	}

}
