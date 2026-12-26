package com.teamwork.backend.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

import com.jayway.jsonpath.JsonPath;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Hạn xác nhận và thu hồi lời mời (issue #35, UC05 kịch bản 2a), với cơ sở dữ liệu thật, cấu hình Spring Security
 * thật và một {@link Clock} cố định để không phải chờ lời mời hết hạn thật.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, InvitationExpiryAndRevokeTests.ClockConfig.class })
class InvitationExpiryAndRevokeTests {

	private static final Instant NOW = Instant.parse("2026-12-20T03:00:00Z");

	/** Thời hạn mặc định của lời mời ({@code INVITATION_TTL}). */
	private static final Duration TTL = Duration.ofDays(7);

	private static final String INVITATIONS_PATH = "/api/invitations";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private MutableClock clock;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private InvitationRepository invitationRepository;

	@Autowired
	private JwtTokenService jwtTokenService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	/** Trưởng nhóm của {@link #group}. */
	private User leader;

	/** Thành viên thường của {@link #group}. */
	private User member;

	/** Đã có tài khoản, chưa thuộc nhóm nào: người được mời trong các test. */
	private User invitee;

	/** Không thuộc nhóm nào. */
	private User outsider;

	/** Trưởng nhóm của {@link #otherGroup}. */
	private User otherLeader;

	private WorkGroup group;

	private WorkGroup otherGroup;

	@BeforeEach
	void createGroups() {
		deleteAllData();
		this.clock.setInstant(NOW);
		this.leader = this.userRepository.save(new User("Trần Hoàng Nam", "leader@example.com", "$2a$10$hash"));
		this.member = this.userRepository.save(new User("Lê Thị Hoa", "member@example.com", "$2a$10$hash"));
		this.invitee = this.userRepository.save(new User("Nguyễn Minh Tuấn", "invitee@example.com", "$2a$10$hash"));
		this.outsider = this.userRepository.save(new User("Phạm Văn Đức", "outsider@example.com", "$2a$10$hash"));
		this.otherLeader = this.userRepository.save(new User("Võ Thị Lan", "other-leader@example.com", "$2a$10$hash"));

		this.group = this.workGroupRepository.save(new WorkGroup("Đồ án Công nghệ phần mềm", null));
		this.otherGroup = this.workGroupRepository.save(new WorkGroup("Nhóm khác", null));
		this.groupMemberRepository.save(new GroupMember(this.group, this.leader, GroupRole.LEADER));
		this.groupMemberRepository.save(new GroupMember(this.group, this.member, GroupRole.MEMBER));
		this.groupMemberRepository.save(new GroupMember(this.otherGroup, this.otherLeader, GroupRole.LEADER));
	}

	/** Các lớp test khác dùng chung CSDL và xóa bảng {@code users}; lời mời và thành viên còn lại sẽ chặn việc đó. */
	@AfterEach
	void deleteAllData() {
		this.invitationRepository.deleteAllInBatch();
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	// ---------------------------------------------------------------- Hạn xác nhận

	/**
	 * Lời mời hết hạn đúng lúc {@code now = expiresAt}: không còn trong danh sách của người được mời và được đổi sang
	 * {@code EXPIRED} khi đọc tới. Lời mời còn hạn vẫn hiện, kèm {@code expiresAt}.
	 */
	@Test
	void myInvitationsHidesExpiredInvitationAndMarksItExpired() throws Exception {
		long expired = saveInvitation(this.group, this.leader, NOW.minus(TTL));
		long valid = saveInvitation(this.otherGroup, this.otherLeader, NOW.minus(TTL).plusSeconds(1));

		this.mockMvc.perform(get(INVITATIONS_PATH).header(AUTHORIZATION, bearerTokenOf(this.invitee)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].id").value(valid))
			.andExpect(jsonPath("$[0].expiresAt").value(NOW.plusSeconds(1).toString()));

		assertThat(statusOf(expired)).isEqualTo("EXPIRED");
		assertThat(statusOf(valid)).isEqualTo("PENDING");
	}

	/** Một giây trước hạn, lời mời vẫn chấp nhận được. */
	@Test
	void invitationCanBeAcceptedUntilJustBeforeExpiresAt() throws Exception {
		long invitationId = saveInvitation(this.group, this.leader, NOW.minus(TTL).plusSeconds(1));

		this.mockMvc.perform(respond(this.invitee, invitationId, "accept")).andExpect(status().isOk());

		assertThat(statusOf(invitationId)).isEqualTo("ACCEPTED");
		assertThat(this.groupMemberRepository.findRole(this.group.getId(), this.invitee.getId())).isPresent();
	}

	/** UC05 kịch bản 2a: lời mời đã hết hạn thì không chấp nhận hay từ chối được; trạng thái được lưu là EXPIRED. */
	@ParameterizedTest
	@ValueSource(strings = { "accept", "decline" })
	void respondingToExpiredInvitationReturns409AndMarksExpired(String action) throws Exception {
		long invitationId = saveInvitation(this.group, this.leader, NOW.minus(TTL));

		this.mockMvc.perform(respond(this.invitee, invitationId, action))
			.andExpect(status().isConflict())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("INVITATION_EXPIRED"))
			.andExpect(jsonPath("$.detail").value("Lời mời đã hết hạn"));

		assertThat(statusOf(invitationId)).isEqualTo("EXPIRED");
		assertThat(this.groupMemberRepository.findRole(this.group.getId(), this.invitee.getId())).isEmpty();

		// Lần sau lời mời đã ở trạng thái EXPIRED trong CSDL, vẫn báo hết hạn
		this.mockMvc.perform(respond(this.invitee, invitationId, action))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVITATION_EXPIRED"));
	}

	/**
	 * Lời mời đã được một API danh sách đổi sang EXPIRED (người được mời còn mở màn 2.3 trong lúc Trưởng nhóm xem danh
	 * sách lời mời đang chờ): chấp nhận, từ chối hay thu hồi sau đó vẫn trả INVITATION_EXPIRED, không trả
	 * INVITATION_NOT_PENDING.
	 */
	@Test
	void invitationExpiredByListingStillReportsExpired() throws Exception {
		long byGroupList = saveInvitation(this.group, this.leader, NOW.minus(TTL));
		this.mockMvc.perform(listGroupInvitations(this.leader, this.group.getId())).andExpect(status().isOk());
		assertThat(statusOf(byGroupList)).isEqualTo("EXPIRED");
		this.mockMvc.perform(respond(this.invitee, byGroupList, "accept"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVITATION_EXPIRED"))
			.andExpect(jsonPath("$.detail").value("Lời mời đã hết hạn"));
		assertThat(this.groupMemberRepository.findRole(this.group.getId(), this.invitee.getId())).isEmpty();

		long byMyList = saveInvitation(this.otherGroup, this.otherLeader, NOW.minus(TTL));
		this.mockMvc.perform(get(INVITATIONS_PATH).header(AUTHORIZATION, bearerTokenOf(this.invitee)))
			.andExpect(status().isOk());
		assertThat(statusOf(byMyList)).isEqualTo("EXPIRED");
		this.mockMvc.perform(respond(this.invitee, byMyList, "decline"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVITATION_EXPIRED"));
		this.mockMvc.perform(revoke(this.otherLeader, this.otherGroup.getId(), byMyList))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVITATION_EXPIRED"));
		assertThat(statusOf(byMyList)).isEqualTo("EXPIRED");
	}

	/**
	 * Email đang có lời mời PENDING đã quá hạn (chưa ai đọc tới) vẫn mời lại được: lời mời cũ đổi sang EXPIRED trước,
	 * không vướng chỉ mục duy nhất một phần. Lời mời mới hết hạn sau {@code INVITATION_TTL}.
	 */
	@Test
	void reinvitingEmailWithStaleExpiredInvitationReturns201() throws Exception {
		long stale = saveInvitation(this.group, this.leader, NOW.minus(TTL).minusSeconds(60));

		String body = this.mockMvc.perform(invite(this.leader, this.group.getId(), "invitee@example.com"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.sentAt").value(NOW.toString()))
			.andExpect(jsonPath("$.expiresAt").value(NOW.plus(TTL).toString()))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		assertThat(statusOf(stale)).isEqualTo("EXPIRED");
		assertThat(statusOf(((Number) JsonPath.read(body, "$.id")).longValue())).isEqualTo("PENDING");
	}

	// ---------------------------------------------------------------- GET /api/groups/{groupId}/invitations

	/**
	 * Trưởng nhóm thấy lời mời đang chờ, còn hạn của nhóm mình, mới nhất đứng đầu. Lời mời quá hạn được đổi sang
	 * EXPIRED; lời mời đã xử lý và lời mời của nhóm khác không có trong danh sách.
	 */
	@Test
	void leaderListsPendingInvitationsOfGroupNewestFirst() throws Exception {
		long older = saveInvitation(this.group, this.leader, "older@example.com", NOW.minus(Duration.ofDays(2)));
		long newer = saveInvitation(this.group, this.leader, "newer@example.com", NOW.minus(Duration.ofDays(1)));
		long expired = saveInvitation(this.group, this.leader, "expired@example.com", NOW.minus(TTL));
		long declined = saveInvitation(this.group, this.leader, "declined@example.com", NOW);
		this.jdbcTemplate.update("UPDATE invitations SET status = 'DECLINED' WHERE id = ?", declined);
		saveInvitation(this.otherGroup, this.otherLeader, "other@example.com", NOW);

		this.mockMvc.perform(listGroupInvitations(this.leader, this.group.getId()))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$", hasSize(2)))
			.andExpect(jsonPath("$[0].*", hasSize(6)))
			.andExpect(jsonPath("$[0].id").value(newer))
			.andExpect(jsonPath("$[0].inviteeEmail").value("newer@example.com"))
			.andExpect(jsonPath("$[0].role").value("MEMBER"))
			.andExpect(jsonPath("$[0].inviter.*", hasSize(2)))
			.andExpect(jsonPath("$[0].inviter.id").value(this.leader.getId()))
			.andExpect(jsonPath("$[0].inviter.fullName").value("Trần Hoàng Nam"))
			.andExpect(jsonPath("$[0].sentAt").value(NOW.minus(Duration.ofDays(1)).toString()))
			.andExpect(jsonPath("$[0].expiresAt").value(NOW.minus(Duration.ofDays(1)).plus(TTL).toString()))
			.andExpect(jsonPath("$[1].id").value(older));

		assertThat(statusOf(expired)).isEqualTo("EXPIRED");
	}

	@Test
	void groupWithoutPendingInvitationsReturnsEmptyArray() throws Exception {
		this.mockMvc.perform(listGroupInvitations(this.leader, this.group.getId()))
			.andExpect(status().isOk())
			.andExpect(content().json("[]"));
	}

	// ---------------------------------------------------------------- POST .../invitations/{invitationId}/revoke

	/**
	 * Thu hồi: lời mời đổi sang REVOKED, người được mời không còn thấy và không chấp nhận được; Trưởng nhóm mời lại
	 * được.
	 */
	@Test
	void revokedInvitationCannotBeAcceptedAndEmailCanBeReinvited() throws Exception {
		long invitationId = saveInvitation(this.group, this.leader, NOW);

		this.mockMvc.perform(revoke(this.leader, this.group.getId(), invitationId))
			.andExpect(status().isNoContent())
			.andExpect(content().string(""));
		assertThat(statusOf(invitationId)).isEqualTo("REVOKED");

		this.mockMvc.perform(get(INVITATIONS_PATH).header(AUTHORIZATION, bearerTokenOf(this.invitee)))
			.andExpect(status().isOk())
			.andExpect(content().json("[]"));
		for (String action : new String[] { "accept", "decline" }) {
			this.mockMvc.perform(respond(this.invitee, invitationId, action))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVITATION_NOT_PENDING"))
				.andExpect(jsonPath("$.detail").value("Lời mời đã được xử lý hoặc đã bị thu hồi"));
		}
		assertThat(this.groupMemberRepository.findRole(this.group.getId(), this.invitee.getId())).isEmpty();

		this.mockMvc.perform(invite(this.leader, this.group.getId(), "invitee@example.com"))
			.andExpect(status().isCreated());
	}

	@ParameterizedTest
	@ValueSource(strings = { "ACCEPTED", "DECLINED", "REVOKED" })
	void revokingProcessedInvitationReturns409(String processedStatus) throws Exception {
		long invitationId = saveInvitation(this.group, this.leader, NOW);
		this.jdbcTemplate.update("UPDATE invitations SET status = ? WHERE id = ?", processedStatus, invitationId);

		this.mockMvc.perform(revoke(this.leader, this.group.getId(), invitationId))
			.andExpect(status().isConflict())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("INVITATION_NOT_PENDING"));

		assertThat(statusOf(invitationId)).isEqualTo(processedStatus);
	}

	@Test
	void revokingExpiredInvitationReturns409AndMarksExpired() throws Exception {
		long invitationId = saveInvitation(this.group, this.leader, NOW.minus(TTL));

		this.mockMvc.perform(revoke(this.leader, this.group.getId(), invitationId))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVITATION_EXPIRED"));

		assertThat(statusOf(invitationId)).isEqualTo("EXPIRED");
	}

	/** Lời mời của nhóm khác, hoặc không tồn tại, trả cùng một lỗi; lời mời của nhóm khác giữ nguyên. */
	@Test
	void revokingInvitationOfAnotherGroupOrMissingInvitationReturns404() throws Exception {
		long otherGroupInvitation = saveInvitation(this.otherGroup, this.otherLeader, NOW);

		for (long invitationId : new long[] { otherGroupInvitation, otherGroupInvitation + 9999 }) {
			this.mockMvc.perform(revoke(this.leader, this.group.getId(), invitationId))
				.andExpect(status().isNotFound())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.detail").value("Không tìm thấy lời mời"));
		}
		assertThat(statusOf(otherGroupInvitation)).isEqualTo("PENDING");
	}

	// ---------------------------------------------------------------- Lời mời là của nhóm

	/**
	 * Người gửi bị hạ xuống MEMBER (#15): lời mời vẫn hiện với người được mời; Trưởng nhóm mới thấy và thu hồi được
	 * lời mời đó, còn người gửi cũ thì không.
	 */
	@Test
	void newLeaderCanRevokeInvitationSentByFormerLeader() throws Exception {
		long invitationId = saveInvitation(this.group, this.leader, NOW);
		swapLeaderWithMember();

		this.mockMvc.perform(get(INVITATIONS_PATH).header(AUTHORIZATION, bearerTokenOf(this.invitee)))
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].inviter.id").value(this.leader.getId()));
		this.mockMvc.perform(listGroupInvitations(this.member, this.group.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].id").value(invitationId))
			.andExpect(jsonPath("$[0].inviter.id").value(this.leader.getId()));
		this.mockMvc.perform(revoke(this.leader, this.group.getId(), invitationId))
			.andExpect(status().isForbidden());

		this.mockMvc.perform(revoke(this.member, this.group.getId(), invitationId)).andExpect(status().isNoContent());
		assertThat(statusOf(invitationId)).isEqualTo("REVOKED");
	}

	/** Người gửi bị hạ vai trò, rồi bị loại khỏi nhóm (#14): lời mời họ đã gửi vẫn chấp nhận được. */
	@Test
	void invitationOfDemotedAndRemovedInviterCanStillBeAccepted() throws Exception {
		long invitationId = saveInvitation(this.group, this.leader, NOW);
		swapLeaderWithMember();
		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?", this.group.getId(),
				this.leader.getId());

		this.mockMvc.perform(respond(this.invitee, invitationId, "accept"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.myRole").value("MEMBER"));
		assertThat(statusOf(invitationId)).isEqualTo("ACCEPTED");
	}

	// ---------------------------------------------------------------- Phân quyền và lỗi chung

	/** Thành viên thường bị chặn ở cả hai API, kể cả khi lời mời không tồn tại (vai trò được kiểm tra trước). */
	@Test
	void memberCallingLeaderOnlyApisReturns403() throws Exception {
		long invitationId = saveInvitation(this.group, this.leader, NOW);

		for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[] {
				listGroupInvitations(this.member, this.group.getId()),
				revoke(this.member, this.group.getId(), invitationId),
				revoke(this.member, this.group.getId(), invitationId + 9999) }) {
			this.mockMvc.perform(request)
				.andExpect(status().isForbidden())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		}
		assertThat(statusOf(invitationId)).isEqualTo("PENDING");
	}

	/**
	 * QĐ04: người ngoài nhóm, kể cả Trưởng nhóm của nhóm khác, nhận cùng lỗi như khi nhóm không tồn tại, không biết
	 * được nhóm có tồn tại hay có lời mời nào.
	 */
	@Test
	void outsiderCallingLeaderOnlyApisGetsSameNotFoundAsMissingGroup() throws Exception {
		long invitationId = saveInvitation(this.group, this.leader, NOW);
		long missingGroupId = this.group.getId() + this.otherGroup.getId() + 9999;

		for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[] {
				listGroupInvitations(this.outsider, this.group.getId()),
				revoke(this.outsider, this.group.getId(), invitationId),
				listGroupInvitations(this.otherLeader, this.group.getId()),
				revoke(this.otherLeader, this.group.getId(), invitationId),
				listGroupInvitations(this.leader, missingGroupId), revoke(this.leader, missingGroupId, invitationId) }) {
			this.mockMvc.perform(request)
				.andExpect(status().isNotFound())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
		}
		assertThat(statusOf(invitationId)).isEqualTo("PENDING");
	}

	@ParameterizedTest
	@ValueSource(strings = { "/api/groups/abc/invitations", "/api/groups/abc/invitations/1/revoke",
			"/api/groups/1/invitations/abc/revoke" })
	void nonNumericIdReturns400(String path) throws Exception {
		MockHttpServletRequestBuilder request = path.endsWith("/revoke") ? post(path) : get(path);

		this.mockMvc.perform(request.header(AUTHORIZATION, bearerTokenOf(this.leader)))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
	}

	// ---------------------------------------------------------------- Tiện ích

	/** Lưu lời mời gửi tới {@code invitee@example.com}, gửi lúc {@code sentAt}, hạn theo {@link #TTL}. */
	private long saveInvitation(WorkGroup targetGroup, User inviter, Instant sentAt) {
		return saveInvitation(targetGroup, inviter, "invitee@example.com", sentAt);
	}

	private long saveInvitation(WorkGroup targetGroup, User inviter, String inviteeEmail, Instant sentAt) {
		return this.invitationRepository.save(new Invitation(targetGroup, inviter, inviteeEmail, sentAt, TTL)).getId();
	}

	/** Như chuyển quyền Trưởng nhóm ở #15: {@link #leader} thành MEMBER, {@link #member} thành LEADER. */
	private void swapLeaderWithMember() {
		this.jdbcTemplate.update(
				"UPDATE group_members SET role = CASE WHEN user_id = ? THEN 'MEMBER' ELSE 'LEADER' END "
						+ "WHERE group_id = ? AND user_id IN (?, ?)",
				this.leader.getId(), this.group.getId(), this.leader.getId(), this.member.getId());
	}

	private MockHttpServletRequestBuilder invite(User caller, long groupId, String email) {
		return post("/api/groups/{groupId}/invitations", groupId).header(AUTHORIZATION, bearerTokenOf(caller))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\": \"" + email + "\"}");
	}

	private MockHttpServletRequestBuilder listGroupInvitations(User caller, long groupId) {
		return get("/api/groups/{groupId}/invitations", groupId).header(AUTHORIZATION, bearerTokenOf(caller));
	}

	private MockHttpServletRequestBuilder revoke(User caller, long groupId, long invitationId) {
		return post("/api/groups/{groupId}/invitations/{invitationId}/revoke", groupId, invitationId)
			.header(AUTHORIZATION, bearerTokenOf(caller));
	}

	private MockHttpServletRequestBuilder respond(User caller, long invitationId, String action) {
		return post(INVITATIONS_PATH + "/{invitationId}/" + action, invitationId).header(AUTHORIZATION,
				bearerTokenOf(caller));
	}

	private String statusOf(long invitationId) {
		return this.jdbcTemplate.queryForObject("SELECT status FROM invitations WHERE id = ?", String.class,
				invitationId);
	}

	private String bearerTokenOf(User user) {
		return "Bearer " + this.jwtTokenService.issueAccessToken(user).getTokenValue();
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ClockConfig {

		@Bean
		@Primary
		MutableClock testClock() {
			return new MutableClock(NOW, ZoneId.of("Asia/Ho_Chi_Minh"));
		}

	}

	/** Đồng hồ đặt được thời điểm, để test hạn lời mời mà không phải chờ. */
	static final class MutableClock extends Clock {

		private final AtomicReference<Instant> currentInstant;

		private final ZoneId zone;

		MutableClock(Instant initialInstant, ZoneId zone) {
			this.currentInstant = new AtomicReference<>(initialInstant);
			this.zone = zone;
		}

		void setInstant(Instant instant) {
			this.currentInstant.set(instant);
		}

		@Override
		public ZoneId getZone() {
			return this.zone;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return new MutableClock(this.currentInstant.get(), zone);
		}

		@Override
		public Instant instant() {
			return this.currentInstant.get();
		}

	}

}
