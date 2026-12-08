package com.teamwork.backend.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.stream.Collectors;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
 * Đổi vai trò thành viên ({@code PATCH /api/groups/{groupId}/members/{userId}}, issue #15, UC04 kịch bản 3a) với CSDL
 * thật và cấu hình Spring Security thật. Nhóm chính có Trưởng nhóm A và hai thành viên thường B, C; nhóm khác có
 * Trưởng nhóm riêng; thêm một người không thuộc nhóm nào.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class GroupMemberRoleControllerTests {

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

	private User leader;

	private User memberB;

	private User memberC;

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
		this.memberB = saveUser("Trần Hoàng Nam", "nam@example.com");
		this.memberC = saveUser("Lê Thị Mai", "mai@example.com");
		this.otherLeader = saveUser("Phạm Đức Anh", "anh@example.com");
		this.outsider = saveUser("Lê Văn C", "outsider@example.com");
		this.groupId = createGroup("Đồ án CNPM", this.leader, this.memberB, this.memberC);
		this.otherGroupId = createGroup("Nhóm khác", this.otherLeader);
	}

	/** Các lớp test khác dùng chung CSDL và xóa bảng {@code users}; dòng thành viên còn lại sẽ chặn việc đó. */
	@AfterEach
	void deleteAllData() {
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	// ---------------------------------------------------------------- Chuyển quyền Trưởng nhóm

	/**
	 * Đặt {@code LEADER} cho B: B thành Trưởng nhóm, A thành thành viên thường. Response là danh sách thành viên mới,
	 * cùng dạng {@code GET .../members}: Trưởng nhóm mới đứng đầu.
	 */
	@Test
	void promotingMemberTransfersLeadership() throws Exception {
		this.mockMvc.perform(changeRole(this.groupId, this.memberB.getId(), "LEADER", this.leader))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$", hasSize(3)))
			.andExpect(jsonPath("$[0].*", hasSize(5)))
			.andExpect(jsonPath("$[0].userId").value(this.memberB.getId()))
			.andExpect(jsonPath("$[0].fullName").value("Trần Hoàng Nam"))
			.andExpect(jsonPath("$[0].email").value("nam@example.com"))
			.andExpect(jsonPath("$[0].role").value("LEADER"))
			.andExpect(jsonPath("$[0].joinedAt", matchesPattern(ISO_UTC_SECONDS)))
			.andExpect(jsonPath("$[1].userId").value(this.leader.getId()))
			.andExpect(jsonPath("$[1].role").value("MEMBER"))
			.andExpect(jsonPath("$[2].userId").value(this.memberC.getId()))
			.andExpect(jsonPath("$[2].role").value("MEMBER"));

		assertThat(rolesInGroup()).containsExactlyInAnyOrderEntriesOf(Map.of(this.leader.getId(), "MEMBER",
				this.memberB.getId(), "LEADER", this.memberC.getId(), "MEMBER"));

		this.mockMvc.perform(get("/api/groups").header(AUTHORIZATION, bearerTokenOf(this.leader)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].myRole").value("MEMBER"))
			.andExpect(jsonPath("$[0].memberCount").value(3));
		this.mockMvc.perform(get("/api/groups").header(AUTHORIZATION, bearerTokenOf(this.memberB)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].myRole").value("LEADER"))
			.andExpect(jsonPath("$[0].memberCount").value(3));
	}

	/**
	 * Quyền mới có hiệu lực ngay ở request kế tiếp, với chính token đã cấp trước khi chuyển: Trưởng nhóm cũ không còn
	 * làm được việc của Trưởng nhóm, Trưởng nhóm mới làm được.
	 */
	@Test
	void oldLeaderLosesLeaderRightsImmediately() throws Exception {
		String tokenOfOldLeader = bearerTokenOf(this.leader);
		String tokenOfNewLeader = bearerTokenOf(this.memberB);

		this.mockMvc.perform(changeRole(this.groupId, this.memberB.getId(), "LEADER", this.leader))
			.andExpect(status().isOk());

		this.mockMvc
			.perform(patch("/api/groups/" + this.groupId).header(AUTHORIZATION, tokenOfOldLeader)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\": \"Tên mới\"}"))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		this.mockMvc
			.perform(delete("/api/groups/" + this.groupId + "/members/" + this.memberC.getId())
				.header(AUTHORIZATION, tokenOfOldLeader))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		this.mockMvc
			.perform(patch("/api/groups/" + this.groupId + "/members/" + this.leader.getId())
				.header(AUTHORIZATION, tokenOfOldLeader)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"role\": \"LEADER\"}"))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		this.mockMvc
			.perform(patch("/api/groups/" + this.groupId).header(AUTHORIZATION, tokenOfNewLeader)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\": \"Tên mới\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Tên mới"));
		assertThat(rolesInGroup()).containsEntry(this.memberB.getId(), "LEADER")
			.containsEntry(this.leader.getId(), "MEMBER");
	}

	// ---------------------------------------------------------------- Không đổi gì hoặc bị chặn

	/** Vai trò trùng vai trò hiện tại: trả danh sách hiện có, không đổi gì. */
	@Test
	void sameRoleAsCurrentIsNoOp() throws Exception {
		this.mockMvc.perform(changeRole(this.groupId, this.memberC.getId(), "MEMBER", this.leader))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[*].userId", contains(this.leader.getId().intValue(),
					this.memberB.getId().intValue(), this.memberC.getId().intValue())))
			.andExpect(jsonPath("$[*].role", contains("LEADER", "MEMBER", "MEMBER")));
		this.mockMvc.perform(changeRole(this.groupId, this.leader.getId(), "LEADER", this.leader))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].userId").value(this.leader.getId()))
			.andExpect(jsonPath("$[0].role").value("LEADER"));

		expectRolesUnchanged();
	}

	/** Trưởng nhóm không tự hạ mình được: nhóm sẽ không còn Trưởng nhóm (màn 2.6 "Không thể tự hạ quyền"). */
	@Test
	void leaderCannotDemoteSelf() throws Exception {
		this.mockMvc.perform(changeRole(this.groupId, this.leader.getId(), "MEMBER", this.leader))
			.andExpect(status().isConflict())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("CANNOT_DEMOTE_LEADER"))
			.andExpect(jsonPath("$.detail").value(
					"Trưởng nhóm không thể tự hạ quyền. Hãy chuyển quyền Trưởng nhóm cho một thành viên khác"));

		expectRolesUnchanged();
	}

	/** {@code role} thiếu, {@code null}, rỗng, hoặc không phải đúng một trong hai giá trị viết hoa. */
	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"role\": null}", "{\"role\": \"\"}", "{\"role\": \"ADMIN\"}",
			"{\"role\": \"leader\"}", "{\"role\": \" LEADER\"}", "{\"role\": 1}" })
	void invalidRoleReturns400WithFieldError(String requestBody) throws Exception {
		this.mockMvc.perform(changeRoleWithBody(this.groupId, this.memberB.getId(), requestBody, this.leader))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("role"));

		expectRolesUnchanged();
	}

	/**
	 * {@code userId} không phải thành viên hiện tại của nhóm: không tồn tại, chỉ thuộc nhóm khác, không thuộc nhóm
	 * nào, hoặc vừa bị loại.
	 */
	@Test
	void changingRoleOfNonMemberReturns404() throws Exception {
		long missingUserId = this.outsider.getId() + 1000;
		for (long userId : new long[] { missingUserId, this.otherLeader.getId(), this.outsider.getId() }) {
			expectMemberNotFound(userId);
		}

		this.mockMvc
			.perform(delete("/api/groups/" + this.groupId + "/members/" + this.memberC.getId())
				.header(AUTHORIZATION, bearerTokenOf(this.leader)))
			.andExpect(status().isNoContent());
		expectMemberNotFound(this.memberC.getId());

		assertThat(rolesInGroup()).containsExactlyInAnyOrderEntriesOf(
				Map.of(this.leader.getId(), "LEADER", this.memberB.getId(), "MEMBER"));
		assertThat(roleOf(this.otherGroupId, this.otherLeader)).isEqualTo("LEADER");
	}

	// ---------------------------------------------------------------- Quyền theo nhóm

	/** Thành viên thường không đổi được vai trò của ai, kể cả tự nâng mình (QĐ03, UC04 kịch bản 4a). */
	@Test
	void regularMemberGets403() throws Exception {
		for (User target : new User[] { this.memberB, this.memberC, this.leader }) {
			for (String role : new String[] { "LEADER", "MEMBER" }) {
				this.mockMvc.perform(changeRole(this.groupId, target.getId(), role, this.memberB))
					.andExpect(status().isForbidden())
					.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
					.andExpect(jsonPath("$.code").value("FORBIDDEN"));
			}
		}

		expectRolesUnchanged();
	}

	/** Người ngoài nhóm nhận đúng lỗi như khi nhóm không tồn tại (mục 6 của {@code docs/api/conventions.md}). */
	@Test
	void outsiderGetsSameNotFoundAsMissingGroup() throws Exception {
		long missingGroupId = this.otherGroupId + 1000;
		for (long id : new long[] { this.groupId, missingGroupId }) {
			this.mockMvc.perform(changeRole(id, this.memberB.getId(), "LEADER", this.outsider))
				.andExpect(status().isNotFound())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
		}

		expectRolesUnchanged();
	}

	/** Truy cập chéo nhóm (#12): Trưởng nhóm của nhóm này không đổi được vai trò trong nhóm kia. */
	@Test
	void leaderOfOneGroupCannotChangeRolesInAnotherGroup() throws Exception {
		this.mockMvc.perform(changeRole(this.groupId, this.memberB.getId(), "LEADER", this.otherLeader))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
		this.mockMvc.perform(changeRole(this.otherGroupId, this.otherLeader.getId(), "MEMBER", this.leader))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));

		expectRolesUnchanged();
		assertThat(roleOf(this.otherGroupId, this.otherLeader)).isEqualTo("LEADER");
	}

	// ---------------------------------------------------------------- Chung

	@Test
	void nonNumericIdsOrMalformedJsonReturn400() throws Exception {
		for (String path : new String[] { "/api/groups/abc/members/" + this.memberB.getId(),
				"/api/groups/" + this.groupId + "/members/abc" }) {
			this.mockMvc
				.perform(patch(path).header(AUTHORIZATION, bearerTokenOf(this.leader))
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"role\": \"LEADER\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		}
		this.mockMvc.perform(changeRoleWithBody(this.groupId, this.memberB.getId(), "{\"role\": ", this.leader))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));

		expectRolesUnchanged();
	}

	@Test
	void requestWithoutTokenReturns401() throws Exception {
		this.mockMvc
			.perform(patch("/api/groups/" + this.groupId + "/members/" + this.memberB.getId())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"role\": \"LEADER\"}"))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		expectRolesUnchanged();
	}

	// ---------------------------------------------------------------- Tiện ích

	private void expectMemberNotFound(long userId) throws Exception {
		this.mockMvc.perform(changeRole(this.groupId, userId, "LEADER", this.leader))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy thành viên"));
	}

	private void expectRolesUnchanged() {
		assertThat(rolesInGroup()).containsExactlyInAnyOrderEntriesOf(Map.of(this.leader.getId(), "LEADER",
				this.memberB.getId(), "MEMBER", this.memberC.getId(), "MEMBER"));
	}

	/** Vai trò của từng người trong nhóm chính, đọc thẳng từ CSDL. */
	private Map<Long, String> rolesInGroup() {
		return this.jdbcTemplate
			.queryForList("SELECT user_id, role FROM group_members WHERE group_id = ?", this.groupId)
			.stream()
			.collect(Collectors.toMap((row) -> ((Number) row.get("user_id")).longValue(),
					(row) -> (String) row.get("role")));
	}

	private String roleOf(long groupId, User user) {
		return this.jdbcTemplate.queryForObject("SELECT role FROM group_members WHERE group_id = ? AND user_id = ?",
				String.class, groupId, user.getId());
	}

	private MockHttpServletRequestBuilder changeRole(long groupId, long userId, String role, User caller) {
		return changeRoleWithBody(groupId, userId, "{\"role\": \"" + role + "\"}", caller);
	}

	private MockHttpServletRequestBuilder changeRoleWithBody(long groupId, long userId, String requestBody,
			User caller) {
		return patch("/api/groups/" + groupId + "/members/" + userId).header(AUTHORIZATION, bearerTokenOf(caller))
			.contentType(MediaType.APPLICATION_JSON)
			.content(requestBody);
	}

	private User saveUser(String fullName, String email) {
		return this.userRepository.save(new User(fullName, email, "$2a$10$hash"));
	}

	/** Người đầu tiên là Trưởng nhóm, những người sau là thành viên thường, vào nhóm theo đúng thứ tự truyền vào. */
	private long createGroup(String name, User leader, User... members) {
		WorkGroup group = this.workGroupRepository.save(new WorkGroup(name, null));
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
