package com.teamwork.backend.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Xem danh sách và loại bỏ thành viên nhóm ({@code /api/groups/{groupId}/members}, issue #14) với CSDL thật và cấu
 * hình Spring Security thật. Nhóm chính có một Trưởng nhóm và hai thành viên thường; nhóm khác có Trưởng nhóm
 * riêng; thêm một người không thuộc nhóm nào.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class GroupMemberControllerTests {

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

	/**
	 * Xóa nhóm thì CSDL xóa luôn nhiệm vụ và cuộc họp của nhóm ({@code ON DELETE CASCADE}), nên sau đó xóa được
	 * {@code users}. Các lớp test khác dùng chung CSDL và xóa bảng {@code users} trước mỗi test.
	 */
	@AfterEach
	void deleteAllData() {
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	// ---------------------------------------------------------------- GET /api/groups/{groupId}/members

	/** Mọi thành viên đều xem được danh sách, với đúng 5 trường của hợp đồng và không lộ mật khẩu. */
	@Test
	void leaderAndMemberSeeTheSameMemberList() throws Exception {
		for (User caller : new User[] { this.leader, this.memberB }) {
			String body = this.mockMvc.perform(listMembers(this.groupId, caller))
				.andExpect(status().isOk())
				.andExpect(content().contentType(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$", hasSize(3)))
				.andExpect(jsonPath("$[0].*", hasSize(5)))
				.andExpect(jsonPath("$[0].userId").value(this.leader.getId()))
				.andExpect(jsonPath("$[0].fullName").value("Nguyễn Minh Tuấn"))
				.andExpect(jsonPath("$[0].email").value("tuan@example.com"))
				.andExpect(jsonPath("$[0].role").value("LEADER"))
				.andExpect(jsonPath("$[0].joinedAt", matchesPattern(ISO_UTC_SECONDS)))
				.andExpect(jsonPath("$[1].userId").value(this.memberB.getId()))
				.andExpect(jsonPath("$[1].role").value("MEMBER"))
				.andExpect(jsonPath("$[2].userId").value(this.memberC.getId()))
				.andExpect(jsonPath("$[2].role").value("MEMBER"))
				.andReturn()
				.getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
			assertThat(body).doesNotContainIgnoringCase("password").doesNotContain("$2a$");
		}
	}

	/** Trưởng nhóm luôn đứng đầu dù vào nhóm sau; các thành viên còn lại xếp theo thời điểm tham gia. */
	@Test
	void listPutsLeaderFirstThenOrdersByJoinTime() throws Exception {
		setJoinedAt(this.leader, "2026-12-03 10:00:00");
		setJoinedAt(this.memberB, "2026-12-02 09:00:00");
		setJoinedAt(this.memberC, "2026-12-01 08:00:00");

		this.mockMvc.perform(listMembers(this.groupId, this.memberB))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[*].userId",
					contains(this.leader.getId().intValue(), this.memberC.getId().intValue(),
							this.memberB.getId().intValue())))
			.andExpect(jsonPath("$[0].joinedAt").value("2026-12-03T10:00:00Z"))
			.andExpect(jsonPath("$[1].joinedAt").value("2026-12-01T08:00:00Z"));
	}

	// ---------------------------------------------------------------- DELETE /api/groups/{groupId}/members/{userId}

	/**
	 * Người bị loại mất quyền ngay ở request kế tiếp, với chính token đã cấp trước khi bị loại (UC04 kịch bản 3b,
	 * QĐ04).
	 */
	@Test
	void removeMemberReturns204AndRevokesAccessImmediately() throws Exception {
		String tokenOfB = bearerTokenOf(this.memberB);

		this.mockMvc.perform(removeMember(this.groupId, this.memberB.getId(), this.leader))
			.andExpect(status().isNoContent())
			.andExpect(content().string(""));

		assertThat(membershipCount(this.groupId, this.memberB)).isZero();
		this.mockMvc.perform(get("/api/groups/" + this.groupId).header(AUTHORIZATION, tokenOfB))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
		this.mockMvc.perform(get("/api/groups/" + this.groupId + "/members").header(AUTHORIZATION, tokenOfB))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		this.mockMvc.perform(get("/api/groups").header(AUTHORIZATION, tokenOfB))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(0)));

		this.mockMvc.perform(get("/api/groups/" + this.groupId).header(AUTHORIZATION, bearerTokenOf(this.leader)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.memberCount").value(2));
		this.mockMvc.perform(listMembers(this.groupId, this.leader))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[*].userId",
					contains(this.leader.getId().intValue(), this.memberC.getId().intValue())));
	}

	/** Nhiệm vụ và cuộc họp của người bị loại được giữ nguyên, để Trưởng nhóm giao lại việc bằng API của #21. */
	@Test
	void removedMemberDataIsKept() throws Exception {
		this.jdbcTemplate.update(
				"INSERT INTO tasks (group_id, title, due_date, assignee_id, creator_id) VALUES (?, ?, CURRENT_DATE, ?, ?)",
				this.groupId, "Viết báo cáo", this.memberB.getId(), this.memberB.getId());
		Long meetingId = this.jdbcTemplate.queryForObject(
				"INSERT INTO meetings (group_id, creator_id, title) VALUES (?, ?, ?) RETURNING id", Long.class,
				this.groupId, this.memberB.getId(), "Họp nhóm");
		this.jdbcTemplate.update("INSERT INTO meeting_participants (meeting_id, user_id) VALUES (?, ?)", meetingId,
				this.memberB.getId());

		this.mockMvc.perform(removeMember(this.groupId, this.memberB.getId(), this.leader))
			.andExpect(status().isNoContent());

		assertThat(this.jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM tasks WHERE group_id = ? AND assignee_id = ? AND creator_id = ?", Long.class,
				this.groupId, this.memberB.getId(), this.memberB.getId()))
			.isEqualTo(1);
		assertThat(this.jdbcTemplate.queryForObject("SELECT creator_id FROM meetings WHERE id = ?", Long.class,
				meetingId))
			.isEqualTo(this.memberB.getId());
		assertThat(this.jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM meeting_participants WHERE meeting_id = ? AND user_id = ?", Long.class,
				meetingId, this.memberB.getId()))
			.isEqualTo(1);
	}

	/** Thành viên thường không loại được ai, kể cả Trưởng nhóm (QĐ03, UC04 kịch bản 4a). */
	@Test
	void regularMemberCannotRemoveAnyone() throws Exception {
		for (User target : new User[] { this.memberC, this.leader }) {
			this.mockMvc.perform(removeMember(this.groupId, target.getId(), this.memberB))
				.andExpect(status().isForbidden())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
			assertThat(membershipCount(this.groupId, target)).isEqualTo(1);
		}
	}

	/** Trưởng nhóm không tự loại được mình, và không loại được Trưởng nhóm khác; nhóm luôn còn Trưởng nhóm. */
	@Test
	void leaderCannotBeRemovedIncludingSelf() throws Exception {
		this.mockMvc.perform(removeMember(this.groupId, this.leader.getId(), this.leader))
			.andExpect(status().isConflict())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("CANNOT_REMOVE_LEADER"))
			.andExpect(jsonPath("$.detail").value("Không thể loại bỏ Trưởng nhóm khỏi nhóm"));
		assertThat(membershipCount(this.groupId, this.leader)).isEqualTo(1);

		// Nhóm có hai Trưởng nhóm (đổi vai trò thuộc #15, ở đây sửa thẳng trong CSDL)
		this.jdbcTemplate.update("UPDATE group_members SET role = 'LEADER' WHERE group_id = ? AND user_id = ?",
				this.groupId, this.memberC.getId());
		this.mockMvc.perform(removeMember(this.groupId, this.memberC.getId(), this.leader))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("CANNOT_REMOVE_LEADER"));
		assertThat(membershipCount(this.groupId, this.memberC)).isEqualTo(1);
	}

	/**
	 * {@code userId} không phải thành viên hiện tại của nhóm: không tồn tại, chỉ thuộc nhóm khác, không thuộc nhóm
	 * nào, hoặc vừa bị loại.
	 */
	@Test
	void removingSomeoneWhoIsNotAMemberReturns404() throws Exception {
		long missingUserId = this.outsider.getId() + 1000;
		for (long userId : new long[] { missingUserId, this.otherLeader.getId(), this.outsider.getId() }) {
			expectMemberNotFound(userId);
		}
		// Dòng thành viên ở nhóm khác không bị đụng tới
		assertThat(membershipCount(this.otherGroupId, this.otherLeader)).isEqualTo(1);

		this.mockMvc.perform(removeMember(this.groupId, this.memberB.getId(), this.leader))
			.andExpect(status().isNoContent());
		expectMemberNotFound(this.memberB.getId());
	}

	// ---------------------------------------------------------------- Quyền theo nhóm

	/** Người ngoài nhóm nhận đúng lỗi như khi nhóm không tồn tại (mục 6 của {@code docs/api/conventions.md}). */
	@Test
	void outsiderGets404OnBothApis() throws Exception {
		long missingGroupId = this.otherGroupId + 1000;
		for (long id : new long[] { this.groupId, missingGroupId }) {
			String body = this.mockMvc.perform(listMembers(id, this.outsider))
				.andExpect(status().isNotFound())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"))
				.andReturn()
				.getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
			assertThat(body).doesNotContain("Đồ án CNPM").doesNotContain("nam@example.com");

			this.mockMvc.perform(removeMember(id, this.memberB.getId(), this.outsider))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
		}
		assertThat(membershipCount(this.groupId, this.memberB)).isEqualTo(1);
	}

	/** Truy cập chéo nhóm (#12): Trưởng nhóm của nhóm này không xem hay loại được thành viên của nhóm kia. */
	@Test
	void leaderOfOneGroupCannotAccessAnotherGroup() throws Exception {
		this.mockMvc.perform(listMembers(this.groupId, this.otherLeader))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		this.mockMvc.perform(removeMember(this.groupId, this.memberB.getId(), this.otherLeader))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
		this.mockMvc.perform(removeMember(this.otherGroupId, this.otherLeader.getId(), this.leader))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));

		assertThat(membershipCount(this.groupId, this.memberB)).isEqualTo(1);
		assertThat(membershipCount(this.otherGroupId, this.otherLeader)).isEqualTo(1);
	}

	// ---------------------------------------------------------------- Chung

	@Test
	void nonNumericIdsReturn400() throws Exception {
		for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[] {
				get("/api/groups/abc/members"), delete("/api/groups/abc/members/" + this.memberB.getId()),
				delete("/api/groups/" + this.groupId + "/members/abc") }) {
			this.mockMvc.perform(request.header(AUTHORIZATION, bearerTokenOf(this.leader)))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		}
	}

	static Stream<MockHttpServletRequestBuilder> requestsWithoutToken() {
		return Stream.of(get("/api/groups/1/members"), delete("/api/groups/1/members/2"));
	}

	@ParameterizedTest
	@MethodSource("requestsWithoutToken")
	void requestWithoutTokenReturns401(MockHttpServletRequestBuilder request) throws Exception {
		this.mockMvc.perform(request)
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		assertThat(this.groupMemberRepository.count()).isEqualTo(4);
	}

	// ---------------------------------------------------------------- Tiện ích

	private void expectMemberNotFound(long userId) throws Exception {
		this.mockMvc.perform(removeMember(this.groupId, userId, this.leader))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy thành viên"));
	}

	private MockHttpServletRequestBuilder listMembers(long groupId, User caller) {
		return get("/api/groups/" + groupId + "/members").header(AUTHORIZATION, bearerTokenOf(caller));
	}

	private MockHttpServletRequestBuilder removeMember(long groupId, long userId, User caller) {
		return delete("/api/groups/" + groupId + "/members/" + userId).header(AUTHORIZATION, bearerTokenOf(caller));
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

	/** {@code joined_at} lưu giờ UTC, không kèm múi giờ. */
	private void setJoinedAt(User user, String utcTimestamp) {
		this.jdbcTemplate.update(
				"UPDATE group_members SET joined_at = CAST(? AS TIMESTAMP) WHERE group_id = ? AND user_id = ?",
				utcTimestamp, this.groupId, user.getId());
	}

	private long membershipCount(long groupId, User user) {
		return this.jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM group_members WHERE group_id = ? AND user_id = ?", Long.class, groupId,
				user.getId());
	}

	private String bearerTokenOf(User user) {
		return "Bearer " + this.jwtTokenService.issueAccessToken(user).getTokenValue();
	}

}
