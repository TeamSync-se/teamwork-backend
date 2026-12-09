package com.teamwork.backend.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.blankOrNullString;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.TimeZone;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Tổng hợp bình chọn và gợi ý khung giờ ({@code GET /api/groups/{groupId}/meetings/{meetingId}/votes}, UC14, #29)
 * với PostgreSQL 17 qua Testcontainers và cấu hình Spring Security thật của ứng dụng.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MeetingVoteSummaryControllerTests {

	private static final TimeZone TEST_TIME_ZONE = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");

	private static final Instant BASE_TIME = Instant.parse("2026-11-26T07:00:00Z");

	private static final String ISO_UTC_SECONDS = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z";

	private static TimeZone originalTimeZone;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtTokenService jwtTokenService;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Autowired
	private MeetingRepository meetingRepository;

	@Autowired
	private MeetingTimeSlotRepository slotRepository;

	@Autowired
	private MeetingParticipantRepository participantRepository;

	@Autowired
	private MeetingVoteRepository voteRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private User leader;

	private User memberAn;

	private User memberBinh;

	private User uninvitedMember;

	private User leaderB;

	private User outsider;

	private long groupAId;

	private long groupBId;

	private long meetingId;

	private long slotEarlierShorterId;

	private long slotEarlierLongerId;

	private long slotLaterSmallestId;

	@BeforeAll
	static void useNonUtcTimeZone() {
		originalTimeZone = TimeZone.getDefault();
		TimeZone.setDefault(TEST_TIME_ZONE);
	}

	@AfterAll
	static void restoreTimeZone() {
		TimeZone.setDefault(originalTimeZone);
	}

	@BeforeEach
	void setUp() {
		deleteAllData();

		this.leader = this.userRepository.saveAndFlush(new User("Nguyễn Minh Tuấn", "tuan@example.com", "$2a$10$hash"));
		this.memberAn = this.userRepository.saveAndFlush(new User("Lê Hoàng An", "an@example.com", "$2a$10$hash"));
		this.memberBinh = this.userRepository.saveAndFlush(new User("Trần Thái Bình", "binh@example.com", "$2a$10$hash"));
		this.uninvitedMember = this.userRepository
			.saveAndFlush(new User("Phạm Quỳnh Chi", "chi@example.com", "$2a$10$hash"));
		this.leaderB = this.userRepository.saveAndFlush(new User("Phạm Văn Dũng", "dung@example.com", "$2a$10$hash"));
		this.outsider = this.userRepository.saveAndFlush(new User("Người Ngoài Nhóm", "ngoai@example.com", "$2a$10$hash"));

		WorkGroup groupA = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm A", "Nhóm chính"));
		WorkGroup groupB = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm B", "Nhóm khác"));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.leader, GroupRole.LEADER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.memberAn, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.memberBinh, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.uninvitedMember, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupB, this.leaderB, GroupRole.LEADER));
		this.groupAId = groupA.getId();
		this.groupBId = groupB.getId();

		Meeting meeting = this.meetingRepository
			.saveAndFlush(new Meeting(this.groupAId, this.leader.getId(), "Họp sprint 2", null, null, BASE_TIME));
		this.meetingId = meeting.getId();

		// Tạo slot muộn nhất trước để kiểm chứng sắp xếp theo startTime/endTime chứ không theo id
		MeetingTimeSlot laterSlot = this.slotRepository.saveAndFlush(new MeetingTimeSlot(this.meetingId,
				Instant.parse("2026-11-28T07:00:00Z"), Instant.parse("2026-11-28T08:00:00Z")));
		MeetingTimeSlot earlierShorter = this.slotRepository.saveAndFlush(new MeetingTimeSlot(this.meetingId,
				Instant.parse("2026-11-28T02:00:00Z"), Instant.parse("2026-11-28T03:00:00Z")));
		MeetingTimeSlot earlierLonger = this.slotRepository.saveAndFlush(new MeetingTimeSlot(this.meetingId,
				Instant.parse("2026-11-28T02:00:00Z"), Instant.parse("2026-11-28T04:00:00Z")));
		this.slotLaterSmallestId = laterSlot.getId();
		this.slotEarlierShorterId = earlierShorter.getId();
		this.slotEarlierLongerId = earlierLonger.getId();

		this.participantRepository.saveAllAndFlush(List.of(
				new MeetingParticipant(this.meetingId, this.leader.getId()),
				new MeetingParticipant(this.meetingId, this.memberAn.getId()),
				new MeetingParticipant(this.meetingId, this.memberBinh.getId())));
	}

	@AfterEach
	void cleanUp() {
		deleteAllData();
	}

	private void deleteAllData() {
		this.voteRepository.deleteAllInBatch();
		this.meetingRepository.deleteAllInBatch();
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	@Test
	void returnsZeroVotesAndAllIsSuggestedFalseWhenNobodyVoted() throws Exception {
		// Thêm người trùng tên với memberAn để kiểm chứng tie-breaker id ↑ ở participants
		User sameNameMember = this.userRepository
			.saveAndFlush(new User("Lê Hoàng An", "an2@example.com", "$2a$10$hash"));
		WorkGroup groupA = this.workGroupRepository.findById(this.groupAId).orElseThrow();
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, sameNameMember, GroupRole.MEMBER));
		this.participantRepository.saveAndFlush(new MeetingParticipant(this.meetingId, sameNameMember.getId()));

		this.mockMvc.perform(getVoteSummary(this.groupAId, this.meetingId, this.leader))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.*", hasSize(7)))
			.andExpect(jsonPath("$.meetingId").value(this.meetingId))
			.andExpect(jsonPath("$.status").value("VOTING"))
			.andExpect(jsonPath("$.totalInvited").value(4))
			.andExpect(jsonPath("$.totalVoted").value(0))
			.andExpect(jsonPath("$.mySelectedSlotIds", empty()))
			.andExpect(jsonPath("$.participants", hasSize(4)))
			.andExpect(jsonPath("$.participants[0].*", hasSize(3)))
			.andExpect(jsonPath("$.participants[*].id", contains(
					this.memberAn.getId().intValue(),
					sameNameMember.getId().intValue(),
					this.leader.getId().intValue(),
					this.memberBinh.getId().intValue())))
			.andExpect(jsonPath("$.participants[*].hasVoted", contains(false, false, false, false)))
			.andExpect(jsonPath("$.timeSlots", hasSize(3)))
			.andExpect(jsonPath("$.timeSlots[0].*", hasSize(6)))
			.andExpect(jsonPath("$.timeSlots[*].id", contains(
					(int) this.slotEarlierShorterId,
					(int) this.slotEarlierLongerId,
					(int) this.slotLaterSmallestId)))
			.andExpect(jsonPath("$.timeSlots[0].startTime").value(matchesPattern(ISO_UTC_SECONDS)))
			.andExpect(jsonPath("$.timeSlots[0].startTime").value("2026-11-28T02:00:00Z"))
			.andExpect(jsonPath("$.timeSlots[0].endTime").value("2026-11-28T03:00:00Z"))
			.andExpect(jsonPath("$.timeSlots[1].startTime").value(matchesPattern(ISO_UTC_SECONDS)))
			.andExpect(jsonPath("$.timeSlots[1].startTime").value("2026-11-28T02:00:00Z"))
			.andExpect(jsonPath("$.timeSlots[1].endTime").value("2026-11-28T04:00:00Z"))
			.andExpect(jsonPath("$.timeSlots[2].startTime").value(matchesPattern(ISO_UTC_SECONDS)))
			.andExpect(jsonPath("$.timeSlots[2].startTime").value("2026-11-28T07:00:00Z"))
			.andExpect(jsonPath("$.timeSlots[2].endTime").value("2026-11-28T08:00:00Z"))
			.andExpect(jsonPath("$.timeSlots[*].voteCount", contains(0, 0, 0)))
			.andExpect(jsonPath("$.timeSlots[*].isSuggested", contains(false, false, false)))
			.andExpect(jsonPath("$.timeSlots[0].voters", empty()))
			.andExpect(jsonPath("$.timeSlots[1].voters", empty()))
			.andExpect(jsonPath("$.timeSlots[2].voters", empty()));
	}

	@Test
	void aggregatesSingleWinningSlotCountsDistinctVotersAndKeepsMeetingVoting() throws Exception {
		// Thêm thành viên trùng tên với memberAn cùng bình chọn slot thắng để kiểm chứng tie-breaker id ↑ ở voters
		User sameNameMember = this.userRepository
			.saveAndFlush(new User("Lê Hoàng An", "an-tie@example.com", "$2a$10$hash"));
		WorkGroup groupA = this.workGroupRepository.findById(this.groupAId).orElseThrow();
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, sameNameMember, GroupRole.MEMBER));
		this.participantRepository.saveAndFlush(new MeetingParticipant(this.meetingId, sameNameMember.getId()));

		// Lưu phiếu theo thứ tự đảo ngược slot để kiểm chứng mySelectedSlotIds sắp xếp theo khung giờ
		this.voteRepository.saveAllAndFlush(List.of(
				new MeetingVote(this.slotLaterSmallestId, this.leader.getId(), BASE_TIME),
				new MeetingVote(this.slotEarlierShorterId, this.leader.getId(), BASE_TIME),
				new MeetingVote(this.slotEarlierLongerId, this.memberAn.getId(), BASE_TIME),
				new MeetingVote(this.slotEarlierShorterId, this.memberAn.getId(), BASE_TIME),
				new MeetingVote(this.slotEarlierShorterId, sameNameMember.getId(), BASE_TIME)));

		// Người đã bình chọn gọi API: totalVoted tính theo DISTINCT user_id (3 chứ không phải 5)
		this.mockMvc.perform(getVoteSummary(this.groupAId, this.meetingId, this.leader))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("VOTING"))
			.andExpect(jsonPath("$.totalInvited").value(4))
			.andExpect(jsonPath("$.totalVoted").value(3))
			.andExpect(jsonPath("$.mySelectedSlotIds", contains(
					(int) this.slotEarlierShorterId,
					(int) this.slotLaterSmallestId)))
			.andExpect(jsonPath("$.participants[*].id", contains(
					this.memberAn.getId().intValue(),
					sameNameMember.getId().intValue(),
					this.leader.getId().intValue(),
					this.memberBinh.getId().intValue())))
			.andExpect(jsonPath("$.participants[*].hasVoted", contains(true, true, true, false)))
			.andExpect(jsonPath("$.timeSlots[*].voteCount", contains(3, 1, 1)))
			.andExpect(jsonPath("$.timeSlots[*].isSuggested", contains(true, false, false)))
			.andExpect(jsonPath("$.timeSlots[0].voters[0].*", hasSize(2)))
			.andExpect(jsonPath("$.timeSlots[0].voters[*].id", contains(
					this.memberAn.getId().intValue(),
					sameNameMember.getId().intValue(),
					this.leader.getId().intValue())))
			.andExpect(jsonPath("$.timeSlots[0].voters[*].fullName",
					contains("Lê Hoàng An", "Lê Hoàng An", "Nguyễn Minh Tuấn")))
			.andExpect(jsonPath("$.timeSlots[1].voters[*].id", contains(this.memberAn.getId().intValue())))
			.andExpect(jsonPath("$.timeSlots[2].voters[*].id", contains(this.leader.getId().intValue())));

		// Người được mời nhưng chưa bình chọn -> mySelectedSlotIds rỗng
		this.mockMvc.perform(getVoteSummary(this.groupAId, this.meetingId, this.memberBinh))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.mySelectedSlotIds", empty()))
			.andExpect(jsonPath("$.totalVoted").value(3));

		assertMeetingStillVoting();
	}

	@Test
	void marksAllTiedHighestVoteSlotsAsSuggestedWithoutChangingStatus() throws Exception {
		this.voteRepository.saveAllAndFlush(List.of(
				new MeetingVote(this.slotEarlierShorterId, this.leader.getId(), BASE_TIME),
				new MeetingVote(this.slotLaterSmallestId, this.leader.getId(), BASE_TIME),
				new MeetingVote(this.slotEarlierShorterId, this.memberAn.getId(), BASE_TIME),
				new MeetingVote(this.slotEarlierLongerId, this.memberAn.getId(), BASE_TIME),
				new MeetingVote(this.slotLaterSmallestId, this.memberBinh.getId(), BASE_TIME)));

		this.mockMvc.perform(getVoteSummary(this.groupAId, this.meetingId, this.memberAn))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("VOTING"))
			.andExpect(jsonPath("$.totalInvited").value(3))
			.andExpect(jsonPath("$.totalVoted").value(3))
			.andExpect(jsonPath("$.timeSlots[*].voteCount", contains(2, 1, 2)))
			.andExpect(jsonPath("$.timeSlots[*].isSuggested", contains(true, false, true)));

		assertMeetingStillVoting();
	}

	@Test
	void returnsVoteSummaryForConfirmedMeeting() throws Exception {
		this.voteRepository.saveAllAndFlush(List.of(
				new MeetingVote(this.slotEarlierLongerId, this.leader.getId(), BASE_TIME),
				new MeetingVote(this.slotEarlierLongerId, this.memberAn.getId(), BASE_TIME)));

		// Chốt cuộc họp trực tiếp trong CSDL (không phụ thuộc #30)
		this.jdbcTemplate.update("UPDATE meetings SET status = 'CONFIRMED', confirmed_slot_id = ? WHERE id = ?",
				this.slotEarlierShorterId, this.meetingId);

		this.mockMvc.perform(getVoteSummary(this.groupAId, this.meetingId, this.memberAn))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.meetingId").value(this.meetingId))
			.andExpect(jsonPath("$.status").value("CONFIRMED"))
			.andExpect(jsonPath("$.totalInvited").value(3))
			.andExpect(jsonPath("$.totalVoted").value(2))
			.andExpect(jsonPath("$.mySelectedSlotIds", contains((int) this.slotEarlierLongerId)))
			.andExpect(jsonPath("$.timeSlots[*].voteCount", contains(0, 2, 0)))
			.andExpect(jsonPath("$.timeSlots[*].isSuggested", contains(false, true, false)));
	}

	@Test
	void allowsUninvitedGroupMemberToViewSummaryWithEmptyMySelectedSlotIds() throws Exception {
		this.voteRepository.saveAndFlush(new MeetingVote(this.slotEarlierShorterId, this.leader.getId(), BASE_TIME));

		// Thành viên thường (MEMBER) không được mời vẫn xem được tổng hợp với mySelectedSlotIds = []
		this.mockMvc.perform(getVoteSummary(this.groupAId, this.meetingId, this.uninvitedMember))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalInvited").value(3))
			.andExpect(jsonPath("$.totalVoted").value(1))
			.andExpect(jsonPath("$.mySelectedSlotIds", empty()))
			.andExpect(jsonPath("$.participants[*].id", contains(
					this.memberAn.getId().intValue(),
					this.leader.getId().intValue(),
					this.memberBinh.getId().intValue())))
			.andExpect(jsonPath("$.timeSlots[0].voteCount").value(1))
			.andExpect(jsonPath("$.timeSlots[0].isSuggested").value(true));

		// Trưởng nhóm (LEADER) không nằm trong meeting_participants của cuộc họp do thành viên khác tạo vẫn xem được
		Meeting memberCreatedMeeting = this.meetingRepository.saveAndFlush(new Meeting(this.groupAId,
				this.memberAn.getId(), "Họp nhóm nhỏ", null, null, BASE_TIME));
		MeetingTimeSlot subSlot = this.slotRepository.saveAndFlush(new MeetingTimeSlot(memberCreatedMeeting.getId(),
				Instant.parse("2026-11-29T02:00:00Z"), Instant.parse("2026-11-29T03:00:00Z")));
		this.participantRepository.saveAllAndFlush(List.of(
				new MeetingParticipant(memberCreatedMeeting.getId(), this.memberAn.getId()),
				new MeetingParticipant(memberCreatedMeeting.getId(), this.memberBinh.getId())));
		this.voteRepository.saveAndFlush(new MeetingVote(subSlot.getId(), this.memberAn.getId(), BASE_TIME));

		this.mockMvc.perform(getVoteSummary(this.groupAId, memberCreatedMeeting.getId(), this.leader))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalInvited").value(2))
			.andExpect(jsonPath("$.totalVoted").value(1))
			.andExpect(jsonPath("$.mySelectedSlotIds", empty()))
			.andExpect(jsonPath("$.participants[*].id", contains(
					this.memberAn.getId().intValue(),
					this.memberBinh.getId().intValue())))
			.andExpect(jsonPath("$.timeSlots[0].voteCount").value(1))
			.andExpect(jsonPath("$.timeSlots[0].isSuggested").value(true));
	}

	@Test
	void reflectsVotesSubmittedUpdatedAndCancelledThroughVoteEndpoint() throws Exception {
		// Bình chọn qua API #28
		this.mockMvc.perform(post("/api/groups/{groupId}/meetings/{meetingId}/votes", this.groupAId, this.meetingId)
				.header(AUTHORIZATION, bearerTokenOf(this.memberAn))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"selectedSlotIds\":[%d,%d]}".formatted(this.slotLaterSmallestId, this.slotEarlierShorterId)))
			.andExpect(status().isOk());

		this.mockMvc.perform(post("/api/groups/{groupId}/meetings/{meetingId}/votes", this.groupAId, this.meetingId)
				.header(AUTHORIZATION, bearerTokenOf(this.leader))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"selectedSlotIds\":[%d]}".formatted(this.slotEarlierShorterId)))
			.andExpect(status().isOk());

		this.mockMvc.perform(getVoteSummary(this.groupAId, this.meetingId, this.memberAn))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalVoted").value(2))
			.andExpect(jsonPath("$.mySelectedSlotIds", contains(
					(int) this.slotEarlierShorterId,
					(int) this.slotLaterSmallestId)))
			.andExpect(jsonPath("$.timeSlots[*].voteCount", contains(2, 0, 1)))
			.andExpect(jsonPath("$.timeSlots[*].isSuggested", contains(true, false, false)));

		// Hủy bình chọn của leader qua API #28 -> tổng hợp cập nhật hasVoted và isSuggested
		this.mockMvc.perform(post("/api/groups/{groupId}/meetings/{meetingId}/votes", this.groupAId, this.meetingId)
				.header(AUTHORIZATION, bearerTokenOf(this.leader))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"selectedSlotIds\":[]}"))
			.andExpect(status().isOk());

		this.mockMvc.perform(getVoteSummary(this.groupAId, this.meetingId, this.leader))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalVoted").value(1))
			.andExpect(jsonPath("$.mySelectedSlotIds", empty()))
			.andExpect(jsonPath("$.participants[*].hasVoted", contains(true, false, false)))
			.andExpect(jsonPath("$.timeSlots[*].voteCount", contains(1, 0, 1)))
			.andExpect(jsonPath("$.timeSlots[*].isSuggested", contains(true, false, true)));
	}

	@Test
	void excludesRemovedGroupMemberFromCountsParticipantsVotersAndRecalculatesSuggested() throws Exception {
		// Ban đầu slotEarlierLongerId thắng (2 phiếu của memberAn và memberBinh), slotEarlierShorterId có 1 phiếu (leader)
		this.voteRepository.saveAllAndFlush(List.of(
				new MeetingVote(this.slotEarlierShorterId, this.leader.getId(), BASE_TIME),
				new MeetingVote(this.slotEarlierLongerId, this.memberAn.getId(), BASE_TIME),
				new MeetingVote(this.slotEarlierLongerId, this.memberBinh.getId(), BASE_TIME)));

		// Loại memberAn và memberBinh khỏi group_members, giữ nguyên bản ghi lịch sử trong meeting_participants và meeting_votes
		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id IN (?, ?)",
				this.groupAId, this.memberAn.getId(), this.memberBinh.getId());

		assertThat(this.participantRepository.findByMeetingId(this.meetingId)).hasSize(3);
		assertThat(this.voteRepository.findBySlotIdIn(
				List.of(this.slotEarlierShorterId, this.slotEarlierLongerId, this.slotLaterSmallestId)))
			.hasSize(3);

		// Người còn trong nhóm thấy tổng hợp đã loại 2 người rời nhóm -> slotEarlierShorterId trở thành gợi ý duy nhất
		this.mockMvc.perform(getVoteSummary(this.groupAId, this.meetingId, this.uninvitedMember))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalInvited").value(1))
			.andExpect(jsonPath("$.totalVoted").value(1))
			.andExpect(jsonPath("$.participants", hasSize(1)))
			.andExpect(jsonPath("$.participants[0].id").value(this.leader.getId()))
			.andExpect(jsonPath("$.participants[0].hasVoted").value(true))
			.andExpect(jsonPath("$.timeSlots[*].voteCount", contains(1, 0, 0)))
			.andExpect(jsonPath("$.timeSlots[*].isSuggested", contains(true, false, false)))
			.andExpect(jsonPath("$.timeSlots[0].voters[*].id", contains(this.leader.getId().intValue())))
			.andExpect(jsonPath("$.timeSlots[1].voters", empty()));

		// Loại nốt leader -> không còn phiếu hợp lệ nào, tất cả isSuggested phải về false
		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.groupAId, this.leader.getId());

		this.mockMvc.perform(getVoteSummary(this.groupAId, this.meetingId, this.uninvitedMember))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalInvited").value(0))
			.andExpect(jsonPath("$.totalVoted").value(0))
			.andExpect(jsonPath("$.participants", empty()))
			.andExpect(jsonPath("$.timeSlots[*].voteCount", contains(0, 0, 0)))
			.andExpect(jsonPath("$.timeSlots[*].isSuggested", contains(false, false, false)));

		// Chính người đã bị loại khỏi nhóm gọi API -> bị chặn 404 NOT_FOUND
		this.mockMvc.perform(getVoteSummary(this.groupAId, this.meetingId, this.memberAn))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void returns400BadRequestWhenGroupIdOrMeetingIdIsNotNumeric() throws Exception {
		assertProblemDetails(
				get("/api/groups/abc/meetings/{meetingId}/votes", this.meetingId)
					.header(AUTHORIZATION, bearerTokenOf(this.memberAn)),
				400, "BAD_REQUEST");

		assertProblemDetails(
				get("/api/groups/{groupId}/meetings/abc/votes", this.groupAId)
					.header(AUTHORIZATION, bearerTokenOf(this.memberAn)),
				400, "BAD_REQUEST");

		// Người ngoài nhóm gửi meetingId không phải số -> ưu tiên 400 BAD_REQUEST trước 404 NOT_FOUND
		assertProblemDetails(
				get("/api/groups/{groupId}/meetings/abc/votes", this.groupAId)
					.header(AUTHORIZATION, bearerTokenOf(this.outsider)),
				400, "BAD_REQUEST");
	}

	@Test
	void enforcesAuthOrderAndBlocksOutsidersAndCrossGroupMeetings() throws Exception {
		// Chưa đăng nhập (kể cả tham số đường dẫn sai) -> 401 UNAUTHORIZED
		assertProblemDetails(get("/api/groups/abc/meetings/xyz/votes"), 401, "UNAUTHORIZED");

		// Token sai định dạng -> 401 UNAUTHORIZED
		assertProblemDetails(
				get("/api/groups/{groupId}/meetings/{meetingId}/votes", this.groupAId, this.meetingId)
					.header(AUTHORIZATION, "Bearer token-khong-hop-le"),
				401, "UNAUTHORIZED");

		// Token hết hạn -> 401 UNAUTHORIZED
		Instant now = Instant.now();
		JwtClaimsSet expiredClaims = JwtClaimsSet.builder()
			.subject(this.memberAn.getId().toString())
			.issuedAt(now.minus(Duration.ofDays(2)))
			.expiresAt(now.minus(Duration.ofDays(1)))
			.build();
		String expiredToken = this.jwtEncoder
			.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), expiredClaims))
			.getTokenValue();
		assertProblemDetails(
				get("/api/groups/{groupId}/meetings/{meetingId}/votes", this.groupAId, this.meetingId)
					.header(AUTHORIZATION, "Bearer " + expiredToken),
				401, "UNAUTHORIZED");

		// Người ngoài nhóm -> 404 NOT_FOUND
		assertProblemDetails(getVoteSummary(this.groupAId, this.meetingId, this.outsider), 404, "NOT_FOUND");

		// Thành viên nhóm B gọi vào nhóm A -> 404 NOT_FOUND
		assertProblemDetails(getVoteSummary(this.groupAId, this.meetingId, this.leaderB), 404, "NOT_FOUND");

		// Thành viên nhóm A gọi meeting thuộc nhóm B -> 404 NOT_FOUND
		Meeting meetingB = this.meetingRepository.saveAndFlush(
				new Meeting(this.groupBId, this.leaderB.getId(), "Họp nhóm B", null, null, BASE_TIME));
		assertProblemDetails(getVoteSummary(this.groupAId, meetingB.getId(), this.leader), 404, "NOT_FOUND");

		// meetingId không tồn tại -> 404 NOT_FOUND
		assertProblemDetails(getVoteSummary(this.groupAId, meetingB.getId() + 9999L, this.memberAn), 404,
				"NOT_FOUND");

		// groupId không tồn tại -> 404 NOT_FOUND
		assertProblemDetails(getVoteSummary(this.groupBId + 9999L, this.meetingId, this.leader), 404, "NOT_FOUND");
	}

	private void assertProblemDetails(MockHttpServletRequestBuilder request, int expectedStatus, String expectedCode)
			throws Exception {
		this.mockMvc.perform(request)
			.andExpect(status().is(expectedStatus))
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.status").value(expectedStatus))
			.andExpect(jsonPath("$.code").value(expectedCode))
			.andExpect(jsonPath("$.detail", not(blankOrNullString())))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	private void assertMeetingStillVoting() {
		String statusInDb = this.jdbcTemplate.queryForObject("SELECT status FROM meetings WHERE id = ?", String.class,
				this.meetingId);
		Long confirmedSlotInDb = this.jdbcTemplate.queryForObject("SELECT confirmed_slot_id FROM meetings WHERE id = ?",
				Long.class, this.meetingId);
		Timestamp updatedAtInDb = this.jdbcTemplate.queryForObject("SELECT updated_at FROM meetings WHERE id = ?",
				Timestamp.class, this.meetingId);
		assertThat(statusInDb).isEqualTo("VOTING");
		assertThat(confirmedSlotInDb).isNull();
		assertThat(updatedAtInDb).isNotNull();
		assertThat(updatedAtInDb.toInstant()).isEqualTo(BASE_TIME);
	}

	private MockHttpServletRequestBuilder getVoteSummary(long groupId, long targetMeetingId, User caller) {
		return get("/api/groups/{groupId}/meetings/{meetingId}/votes", groupId, targetMeetingId)
			.header(AUTHORIZATION, bearerTokenOf(caller));
	}

	private String bearerTokenOf(User user) {
		return "Bearer " + this.jwtTokenService.issueAccessToken(user).getTokenValue();
	}

}
