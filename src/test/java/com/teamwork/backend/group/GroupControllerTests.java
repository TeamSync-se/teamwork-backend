package com.teamwork.backend.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Tạo nhóm và xem nhóm đã tham gia ({@code /api/groups}, UC03) với cơ sở dữ liệu thật và cấu hình Spring Security
 * thật của ứng dụng.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class GroupControllerTests {

	private static final String GROUPS_PATH = "/api/groups";

	private static final String ISO_UTC_SECONDS = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private JwtTokenService jwtTokenService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private User userA;

	private User userB;

	/** Không thuộc nhóm nào trong các test. */
	private User outsider;

	@BeforeEach
	void createAccounts() {
		deleteAllData();
		this.userA = this.userRepository.save(new User("Nguyễn Văn A", "a@example.com", "$2a$10$hashA"));
		this.userB = this.userRepository.save(new User("Trần Thị B", "b@example.com", "$2a$10$hashB"));
		this.outsider = this.userRepository.save(new User("Lê Văn C", "c@example.com", "$2a$10$hashC"));
	}

	/**
	 * Các lớp test khác dùng chung CSDL và xóa bảng {@code users} trước mỗi test; còn dòng thành viên nhóm thì
	 * khóa ngoại chặn việc xóa đó.
	 */
	@AfterEach
	void deleteAllData() {
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	// ---------------------------------------------------------------- POST /api/groups

	@Test
	void createGroupReturns201AndMakesCreatorLeader() throws Exception {
		String body = this.mockMvc
			.perform(createGroup(this.userA, json("  Đồ án Công nghệ phần mềm  ", "  Quản lý tiến độ nhóm  ")))
			.andExpect(status().isCreated())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			// Đúng 6 trường của hợp đồng
			.andExpect(jsonPath("$.*", hasSize(6)))
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.name").value("Đồ án Công nghệ phần mềm"))
			.andExpect(jsonPath("$.description").value("Quản lý tiến độ nhóm"))
			.andExpect(jsonPath("$.myRole").value("LEADER"))
			.andExpect(jsonPath("$.memberCount").value(1))
			.andExpect(jsonPath("$.createdAt", matchesPattern(ISO_UTC_SECONDS)))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		long groupId = ((Number) JsonPath.read(body, "$.id")).longValue();
		Map<String, Object> member = this.jdbcTemplate
			.queryForMap("SELECT user_id, role FROM group_members WHERE group_id = ?", groupId);
		assertThat(member).containsEntry("user_id", this.userA.getId()).containsEntry("role", "LEADER");
	}

	/** Mô tả không bắt buộc; mô tả rỗng được lưu và trả về là {@code null}. */
	@ParameterizedTest
	@ValueSource(strings = { "{\"name\": \"Nhóm A\"}", "{\"name\": \"Nhóm A\", \"description\": null}",
			"{\"name\": \"Nhóm A\", \"description\": \"\"}", "{\"name\": \"Nhóm A\", \"description\": \"   \"}" })
	void descriptionIsOptional(String requestBody) throws Exception {
		this.mockMvc.perform(createGroup(this.userA, requestBody))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.*", hasSize(6)))
			.andExpect(jsonPath("$.description").value(nullValue()));
		assertThat(this.jdbcTemplate.queryForObject("SELECT description FROM work_groups", String.class)).isNull();
	}

	@Test
	void nameAndDescriptionAtMaxLengthAreAccepted() throws Exception {
		this.mockMvc.perform(createGroup(this.userA, json("n".repeat(100), "d".repeat(500))))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.name").value("n".repeat(100)))
			.andExpect(jsonPath("$.description").value("d".repeat(500)));
	}

	static Stream<Arguments> invalidRequests() {
		return Stream.of(arguments("{\"description\": \"Mô tả\"}", "name", "Tên nhóm không được để trống"),
				arguments("{\"name\": null}", "name", "Tên nhóm không được để trống"),
				arguments(json("", null), "name", "Tên nhóm không được để trống"),
				arguments(json("   ", null), "name", "Tên nhóm không được để trống"),
				arguments(json("n".repeat(101), null), "name", "Tên nhóm tối đa 100 ký tự"),
				arguments(json("Nhóm A", "d".repeat(501)), "description", "Mô tả nhóm tối đa 500 ký tự"));
	}

	/** UC03 kịch bản 4a: tên nhóm trống hoặc không hợp lệ thì báo lỗi, không lưu gì. */
	@ParameterizedTest
	@MethodSource("invalidRequests")
	void invalidRequestReturns400WithFieldError(String requestBody, String field, String message) throws Exception {
		this.mockMvc.perform(createGroup(this.userA, requestBody))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value(field))
			.andExpect(jsonPath("$.errors[0].message").value(message));
		assertThat(this.workGroupRepository.count()).isZero();
		assertThat(this.groupMemberRepository.count()).isZero();
	}

	/** Token còn hạn nhưng tài khoản không còn: trả 401 như {@code GET /api/users/me}, không phải 500. */
	@Test
	void createGroupWithTokenOfDeletedAccountReturns401() throws Exception {
		MockHttpServletRequestBuilder request = createGroup(this.userA, json("Nhóm A", null));
		this.userRepository.delete(this.userA);

		this.mockMvc.perform(request)
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		assertThat(this.workGroupRepository.count()).isZero();
	}

	// ---------------------------------------------------------------- GET /api/groups

	/** QĐ02: mỗi người chỉ thấy nhóm mình tham gia, nhóm tham gia gần nhất đứng đầu. */
	@Test
	void listReturnsOnlyGroupsCallerBelongsTo() throws Exception {
		long groupA1 = createGroupVia(this.userA, "Nhóm A1");
		long groupA2 = createGroupVia(this.userA, "Nhóm A2");
		long groupB1 = createGroupVia(this.userB, "Nhóm B1");

		this.mockMvc.perform(get(GROUPS_PATH).header(AUTHORIZATION, bearerTokenOf(this.userA)))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$", hasSize(2)))
			.andExpect(jsonPath("$[0].id").value(groupA2))
			.andExpect(jsonPath("$[1].id").value(groupA1))
			.andExpect(jsonPath("$[0].*", hasSize(6)))
			.andExpect(jsonPath("$[0].name").value("Nhóm A2"))
			.andExpect(jsonPath("$[0].myRole").value("LEADER"))
			.andExpect(jsonPath("$[0].memberCount").value(1))
			.andExpect(jsonPath("$[0].createdAt", matchesPattern(ISO_UTC_SECONDS)));

		this.mockMvc.perform(get(GROUPS_PATH).header(AUTHORIZATION, bearerTokenOf(this.userB)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].id").value(groupB1));
	}

	@Test
	void listOfUserWithoutGroupsIsEmptyArray() throws Exception {
		createGroupVia(this.userA, "Nhóm A1");

		this.mockMvc.perform(get(GROUPS_PATH).header(AUTHORIZATION, bearerTokenOf(this.outsider)))
			.andExpect(status().isOk())
			.andExpect(content().json("[]"));
	}

	/** Một người vừa là Trưởng nhóm của nhóm mình tạo, vừa là thành viên của nhóm người khác. */
	@Test
	void userCanBelongToManyGroupsWithDifferentRoles() throws Exception {
		long groupOfA = createGroupVia(this.userA, "Nhóm của A");
		long groupOfB = createGroupVia(this.userB, "Nhóm của B");
		addMember(groupOfA, this.userB);

		this.mockMvc.perform(get(GROUPS_PATH).header(AUTHORIZATION, bearerTokenOf(this.userB)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(2)))
			.andExpect(jsonPath("$[?(@.id == " + groupOfA + ")].myRole", contains("MEMBER")))
			.andExpect(jsonPath("$[?(@.id == " + groupOfA + ")].memberCount", contains(2)))
			.andExpect(jsonPath("$[?(@.id == " + groupOfB + ")].myRole", contains("LEADER")))
			.andExpect(jsonPath("$[?(@.id == " + groupOfB + ")].memberCount", contains(1)));
	}

	// ---------------------------------------------------------------- GET /api/groups/{groupId}

	@Test
	void memberCanViewGroupDetailWithOwnRole() throws Exception {
		long groupId = createGroupVia(this.userA, "Đồ án CNPM");
		addMember(groupId, this.userB);

		this.mockMvc.perform(get(GROUPS_PATH + "/" + groupId).header(AUTHORIZATION, bearerTokenOf(this.userA)))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.*", hasSize(6)))
			.andExpect(jsonPath("$.id").value(groupId))
			.andExpect(jsonPath("$.name").value("Đồ án CNPM"))
			.andExpect(jsonPath("$.description").value(nullValue()))
			.andExpect(jsonPath("$.myRole").value("LEADER"))
			.andExpect(jsonPath("$.memberCount").value(2))
			.andExpect(jsonPath("$.createdAt", matchesPattern(ISO_UTC_SECONDS)));

		this.mockMvc.perform(get(GROUPS_PATH + "/" + groupId).header(AUTHORIZATION, bearerTokenOf(this.userB)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.myRole").value("MEMBER"))
			.andExpect(jsonPath("$.memberCount").value(2));
	}

	/**
	 * Người ngoài nhóm nhận đúng lỗi như khi nhóm không tồn tại (mục 6 của {@code docs/api/conventions.md}), nên
	 * không dò được nhóm nào có tồn tại.
	 */
	@Test
	void outsiderGetsSameNotFoundAsMissingGroup() throws Exception {
		long groupId = createGroupVia(this.userA, "Nhóm A1");
		long missingGroupId = groupId + 1000;

		String outsiderBody = this.mockMvc
			.perform(get(GROUPS_PATH + "/" + groupId).header(AUTHORIZATION, bearerTokenOf(this.outsider)))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		// Không lộ dữ liệu của nhóm trong body lỗi
		assertThat(outsiderBody).doesNotContain("Nhóm A1");

		this.mockMvc
			.perform(get(GROUPS_PATH + "/" + missingGroupId).header(AUTHORIZATION, bearerTokenOf(this.outsider)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
	}

	/** Truy cập chéo nhóm (issue #12): Trưởng nhóm của nhóm này không xem được nhóm khác, và ngược lại. */
	@Test
	void memberOfOneGroupCannotReadAnotherGroup() throws Exception {
		long groupOfA = createGroupVia(this.userA, "Nhóm của A");
		long groupOfB = createGroupVia(this.userB, "Nhóm của B");

		this.mockMvc.perform(get(GROUPS_PATH + "/" + groupOfB).header(AUTHORIZATION, bearerTokenOf(this.userA)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
		this.mockMvc.perform(get(GROUPS_PATH + "/" + groupOfA).header(AUTHORIZATION, bearerTokenOf(this.userB)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void nonNumericGroupIdReturns400() throws Exception {
		this.mockMvc.perform(get(GROUPS_PATH + "/abc").header(AUTHORIZATION, bearerTokenOf(this.userA)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
	}

	// ---------------------------------------------------------------- Chung

	static Stream<MockHttpServletRequestBuilder> requestsWithoutToken() {
		return Stream.of(post(GROUPS_PATH).contentType(MediaType.APPLICATION_JSON).content(json("Nhóm A", null)),
				get(GROUPS_PATH), get(GROUPS_PATH + "/1"));
	}

	@ParameterizedTest
	@MethodSource("requestsWithoutToken")
	void requestWithoutTokenReturns401(MockHttpServletRequestBuilder request) throws Exception {
		this.mockMvc.perform(request)
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		assertThat(this.workGroupRepository.count()).isZero();
	}

	// ---------------------------------------------------------------- Tiện ích

	private MockHttpServletRequestBuilder createGroup(User user, String requestBody) {
		return post(GROUPS_PATH).header(AUTHORIZATION, bearerTokenOf(user))
			.contentType(MediaType.APPLICATION_JSON)
			.content(requestBody);
	}

	/** Tạo nhóm qua API, trả id nhóm. */
	private long createGroupVia(User user, String name) throws Exception {
		String body = this.mockMvc.perform(createGroup(user, json(name, null)))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		return ((Number) JsonPath.read(body, "$.id")).longValue();
	}

	/**
	 * Thêm thẳng vào CSDL để test ở đây chỉ phụ thuộc API nhóm. Luồng mời và chấp nhận lời mời (UC04, UC05) được
	 * kiểm tra ở {@code InvitationControllerTests}.
	 */
	private void addMember(long groupId, User user) {
		WorkGroup group = this.workGroupRepository.findById(groupId).orElseThrow();
		this.groupMemberRepository.save(new GroupMember(group, user, GroupRole.MEMBER));
	}

	private String bearerTokenOf(User user) {
		return "Bearer " + this.jwtTokenService.issueAccessToken(user).getTokenValue();
	}

	private static String json(String name, String description) {
		return "{\"name\": " + quoted(name) + ", \"description\": " + quoted(description) + "}";
	}

	private static String quoted(String value) {
		return (value != null) ? "\"" + value + "\"" : "null";
	}

}
