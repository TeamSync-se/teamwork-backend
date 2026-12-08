package com.teamwork.backend.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.stream.Stream;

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
 * Sửa tên và mô tả nhóm ({@code PATCH /api/groups/{groupId}}, issue #15, UC04 kịch bản 3c) với CSDL thật và cấu
 * hình Spring Security thật. Nhóm chính có một Trưởng nhóm và một thành viên thường; nhóm khác có Trưởng nhóm riêng;
 * thêm một người không thuộc nhóm nào.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class GroupUpdateControllerTests {

	private static final String ISO_UTC_SECONDS = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z";

	private static final String ORIGINAL_NAME = "Đồ án CNPM";

	private static final String ORIGINAL_DESCRIPTION = "Mô tả ban đầu";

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

	private User leader;

	private User member;

	/** Trưởng nhóm của nhóm khác, không thuộc nhóm chính. */
	private User otherLeader;

	/** Không thuộc nhóm nào. */
	private User outsider;

	private long groupId;

	private long otherGroupId;

	@BeforeEach
	void createGroups() {
		deleteAllData();
		this.leader = saveUser("Nguyễn Minh Tuấn", "tuan@example.com");
		this.member = saveUser("Trần Hoàng Nam", "nam@example.com");
		this.otherLeader = saveUser("Phạm Đức Anh", "anh@example.com");
		this.outsider = saveUser("Lê Văn C", "outsider@example.com");
		this.groupId = createGroup(ORIGINAL_NAME, ORIGINAL_DESCRIPTION, this.leader, this.member);
		this.otherGroupId = createGroup("Nhóm khác", null, this.otherLeader);
	}

	/** Các lớp test khác dùng chung CSDL và xóa bảng {@code users}; dòng thành viên còn lại sẽ chặn việc đó. */
	@AfterEach
	void deleteAllData() {
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	// ---------------------------------------------------------------- Sửa thành công

	/** Trả nhóm theo đúng 6 trường của mục 1 trong hợp đồng, tên và mô tả đã bỏ khoảng trắng hai đầu. */
	@Test
	void leaderUpdatesNameAndDescription() throws Exception {
		this.mockMvc
			.perform(updateGroup(this.groupId, this.leader,
					"{\"name\": \"  Đồ án Công nghệ phần mềm  \", \"description\": \"  Phạm vi mới  \"}"))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.*", hasSize(6)))
			.andExpect(jsonPath("$.id").value(this.groupId))
			.andExpect(jsonPath("$.name").value("Đồ án Công nghệ phần mềm"))
			.andExpect(jsonPath("$.description").value("Phạm vi mới"))
			.andExpect(jsonPath("$.myRole").value("LEADER"))
			.andExpect(jsonPath("$.memberCount").value(2))
			.andExpect(jsonPath("$.createdAt", matchesPattern(ISO_UTC_SECONDS)));

		assertThat(savedGroup(this.groupId)).containsEntry("name", "Đồ án Công nghệ phần mềm")
			.containsEntry("description", "Phạm vi mới");
	}

	@Test
	void sendingOnlyNameKeepsDescription() throws Exception {
		this.mockMvc.perform(updateGroup(this.groupId, this.leader, "{\"name\": \"Tên mới\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Tên mới"))
			.andExpect(jsonPath("$.description").value(ORIGINAL_DESCRIPTION));

		assertThat(savedGroup(this.groupId)).containsEntry("name", "Tên mới")
			.containsEntry("description", ORIGINAL_DESCRIPTION);
	}

	@Test
	void sendingOnlyDescriptionKeepsName() throws Exception {
		this.mockMvc.perform(updateGroup(this.groupId, this.leader, "{\"description\": \"Mô tả mới\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value(ORIGINAL_NAME))
			.andExpect(jsonPath("$.description").value("Mô tả mới"));

		assertThat(savedGroup(this.groupId)).containsEntry("name", ORIGINAL_NAME)
			.containsEntry("description", "Mô tả mới");
	}

	/** Gửi mô tả {@code null}, rỗng hoặc chỉ có khoảng trắng là xóa mô tả; tên giữ nguyên. */
	@ParameterizedTest
	@ValueSource(strings = { "{\"description\": null}", "{\"description\": \"\"}", "{\"description\": \"   \"}" })
	void emptyDescriptionClearsIt(String requestBody) throws Exception {
		this.mockMvc.perform(updateGroup(this.groupId, this.leader, requestBody))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.*", hasSize(6)))
			.andExpect(jsonPath("$.name").value(ORIGINAL_NAME))
			.andExpect(jsonPath("$.description").value(nullValue()));

		assertThat(savedGroup(this.groupId)).containsEntry("name", ORIGINAL_NAME).containsEntry("description", null);
	}

	@Test
	void nameAndDescriptionAtMaxLengthAreAccepted() throws Exception {
		String requestBody = "{\"name\": \"" + "n".repeat(100) + "\", \"description\": \"" + "d".repeat(500) + "\"}";
		this.mockMvc.perform(updateGroup(this.groupId, this.leader, requestBody))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("n".repeat(100)))
			.andExpect(jsonPath("$.description").value("d".repeat(500)));
	}

	/** Mọi thành viên thấy tên và mô tả mới ở danh sách nhóm và chi tiết nhóm. */
	@Test
	void membersSeeUpdatedGroup() throws Exception {
		this.mockMvc
			.perform(updateGroup(this.groupId, this.leader, "{\"name\": \"Tên mới\", \"description\": \"Mô tả mới\"}"))
			.andExpect(status().isOk());

		this.mockMvc.perform(get("/api/groups").header(AUTHORIZATION, bearerTokenOf(this.member)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].name").value("Tên mới"))
			.andExpect(jsonPath("$[0].description").value("Mô tả mới"))
			.andExpect(jsonPath("$[0].myRole").value("MEMBER"));
		this.mockMvc.perform(get("/api/groups/" + this.groupId).header(AUTHORIZATION, bearerTokenOf(this.member)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Tên mới"))
			.andExpect(jsonPath("$.description").value("Mô tả mới"));
	}

	// ---------------------------------------------------------------- Dữ liệu không hợp lệ

	static Stream<Arguments> invalidRequests() {
		return Stream.of(arguments("{\"name\": null}", "name", "Tên nhóm không được để trống"),
				arguments("{\"name\": \"\"}", "name", "Tên nhóm không được để trống"),
				arguments("{\"name\": \"   \", \"description\": \"Mô tả\"}", "name", "Tên nhóm không được để trống"),
				arguments("{\"name\": \"" + "n".repeat(101) + "\"}", "name", "Tên nhóm tối đa 100 ký tự"),
				arguments("{\"description\": \"" + "d".repeat(501) + "\"}", "description",
						"Mô tả nhóm tối đa 500 ký tự"));
	}

	/** Tên hoặc mô tả sai: báo lỗi đúng trường, thông tin nhóm không đổi. */
	@ParameterizedTest
	@MethodSource("invalidRequests")
	void invalidFieldReturns400WithFieldError(String requestBody, String field, String message) throws Exception {
		this.mockMvc.perform(updateGroup(this.groupId, this.leader, requestBody))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value(field))
			.andExpect(jsonPath("$.errors[0].message").value(message));

		expectGroupUnchanged();
	}

	/** Body không có trường nào: lỗi không gắn với trường nào, như {@code PATCH} nhiệm vụ. */
	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"memberCount\": 9}" })
	void bodyWithoutAnyUpdatableFieldReturns400(String requestBody) throws Exception {
		this.mockMvc.perform(updateGroup(this.groupId, this.leader, requestBody))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value(nullValue()))
			.andExpect(jsonPath("$.errors[0].message").value("Cần cung cấp ít nhất một trường để cập nhật"));

		expectGroupUnchanged();
	}

	/** JSON hỏng, không phải đối tượng, hoặc tên và mô tả không phải chuỗi: không tự đổi kiểu rồi lưu. */
	@ParameterizedTest
	@ValueSource(strings = { "{\"name\": ", "[]", "\"Tên mới\"", "{\"name\": 123}", "{\"name\": true}",
			"{\"description\": [\"a\"]}", "{\"description\": {}}" })
	void malformedOrWrongTypeBodyReturns400BadRequest(String requestBody) throws Exception {
		this.mockMvc.perform(updateGroup(this.groupId, this.leader, requestBody))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));

		expectGroupUnchanged();
	}

	// ---------------------------------------------------------------- Quyền theo nhóm

	/** Thành viên thường không sửa được nhóm (QĐ03, UC04 kịch bản 4a). */
	@Test
	void regularMemberGets403() throws Exception {
		this.mockMvc.perform(updateGroup(this.groupId, this.member, "{\"name\": \"Tên mới\"}"))
			.andExpect(status().isForbidden())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		expectGroupUnchanged();
	}

	/** Người ngoài nhóm nhận đúng lỗi như khi nhóm không tồn tại (mục 6 của {@code docs/api/conventions.md}). */
	@Test
	void outsiderGetsSameNotFoundAsMissingGroup() throws Exception {
		long missingGroupId = this.otherGroupId + 1000;
		for (long id : new long[] { this.groupId, missingGroupId }) {
			this.mockMvc.perform(updateGroup(id, this.outsider, "{\"name\": \"Tên mới\"}"))
				.andExpect(status().isNotFound())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
		}

		expectGroupUnchanged();
	}

	/** Truy cập chéo nhóm (#12): Trưởng nhóm của nhóm này không sửa được nhóm kia. */
	@Test
	void leaderOfOneGroupCannotUpdateAnotherGroup() throws Exception {
		this.mockMvc.perform(updateGroup(this.groupId, this.otherLeader, "{\"name\": \"Tên mới\"}"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		this.mockMvc.perform(updateGroup(this.otherGroupId, this.leader, "{\"name\": \"Tên mới\"}"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		expectGroupUnchanged();
		assertThat(savedGroup(this.otherGroupId)).containsEntry("name", "Nhóm khác");
	}

	// ---------------------------------------------------------------- Chung

	@Test
	void nonNumericGroupIdReturns400() throws Exception {
		this.mockMvc.perform(updateGroup("abc", this.leader, "{\"name\": \"Tên mới\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
	}

	@Test
	void requestWithoutTokenReturns401() throws Exception {
		this.mockMvc
			.perform(patch("/api/groups/" + this.groupId).contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\": \"Tên mới\"}"))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		expectGroupUnchanged();
	}

	// ---------------------------------------------------------------- Tiện ích

	private void expectGroupUnchanged() {
		assertThat(savedGroup(this.groupId)).containsEntry("name", ORIGINAL_NAME)
			.containsEntry("description", ORIGINAL_DESCRIPTION);
	}

	private Map<String, Object> savedGroup(long id) {
		return this.jdbcTemplate.queryForMap("SELECT name, description FROM work_groups WHERE id = ?", id);
	}

	private MockHttpServletRequestBuilder updateGroup(Object groupId, User caller, String requestBody) {
		return patch("/api/groups/" + groupId).header(AUTHORIZATION, bearerTokenOf(caller))
			.contentType(MediaType.APPLICATION_JSON)
			.content(requestBody);
	}

	private User saveUser(String fullName, String email) {
		return this.userRepository.save(new User(fullName, email, "$2a$10$hash"));
	}

	/** Người đầu tiên là Trưởng nhóm, những người sau là thành viên thường. */
	private long createGroup(String name, String description, User leader, User... members) {
		WorkGroup group = this.workGroupRepository.save(new WorkGroup(name, description));
		this.groupMemberRepository.save(new GroupMember(group, leader, GroupRole.LEADER));
		for (User member : members) {
			this.groupMemberRepository.save(new GroupMember(group, member, GroupRole.MEMBER));
		}
		return group.getId();
	}

	private String bearerTokenOf(User user) {
		return "Bearer " + this.jwtTokenService.issueAccessToken(user).getTokenValue();
	}

}
