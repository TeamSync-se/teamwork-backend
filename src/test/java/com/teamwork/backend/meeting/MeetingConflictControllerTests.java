package com.teamwork.backend.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.blankOrNullString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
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
 * Kiểm thử tích hợp 2 API cảnh báo cuộc họp trùng lịch (#40):
 * {@code POST /api/groups/{groupId}/meeting-conflict-checks} và
 * {@code GET /api/groups/{groupId}/meetings/{meetingId}/conflicts} với PostgreSQL 17 qua Testcontainers và
 * cấu hình Spring Security thật của ứng dụng.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, MeetingConflictControllerTests.ClockConfig.class })
class MeetingConflictControllerTests {

	private static final Instant FIXED_NOW = Instant.parse("2026-11-26T07:00:00Z");

	private static final TimeZone TEST_TIME_ZONE = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");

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
	private UserRepository userRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private MutableClock mutableClock;

	private User leaderA;

	private User memberAn;

	private User memberBinh;

	private User memberDung;

	private User memberDang;

	private User memberSameNameFirst;

	private User memberSameNameSecond;

	private User uninvitedA;

	private User leaderBOnly;

	private User outsider;

	private WorkGroup groupA;

	private WorkGroup groupB;

	private long groupAId;

	private long groupBId;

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
		this.mutableClock.setInstant(FIXED_NOW);
		deleteAllData();

		this.leaderA = this.userRepository.saveAndFlush(new User("Nguyễn Minh Tuấn", "tuan@example.com", "$2a$10$hash"));
		this.memberAn = this.userRepository.saveAndFlush(new User("Lê Hoàng An", "an@example.com", "$2a$10$hash"));
		this.memberBinh = this.userRepository.saveAndFlush(new User("Trần Thái Bình", "binh@example.com", "$2a$10$hash"));
		this.memberDung = this.userRepository.saveAndFlush(new User("Dũng Văn Hùng", "dung@example.com", "$2a$10$hash"));
		this.memberDang = this.userRepository.saveAndFlush(new User("Đặng Văn Hùng", "dang@example.com", "$2a$10$hash"));
		this.memberSameNameFirst = this.userRepository
			.saveAndFlush(new User("Phạm Anh", "anh1@example.com", "$2a$10$hash"));
		this.memberSameNameSecond = this.userRepository
			.saveAndFlush(new User("Phạm Anh", "anh2@example.com", "$2a$10$hash"));
		this.uninvitedA = this.userRepository.saveAndFlush(new User("Vũ Khác", "khac@example.com", "$2a$10$hash"));
		this.leaderBOnly = this.userRepository.saveAndFlush(new User("Trưởng Nhóm B", "leaderb@example.com", "$2a$10$hash"));
		this.outsider = this.userRepository.saveAndFlush(new User("Người Ngoài", "ngoai@example.com", "$2a$10$hash"));

		this.groupA = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm A", "Nhóm chính"));
		this.groupB = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm B", "Nhóm khác"));
		this.groupAId = this.groupA.getId();
		this.groupBId = this.groupB.getId();

		// Nhóm A: leaderA, memberAn, memberBinh, memberDung, memberDang, memberSameNameFirst, memberSameNameSecond, uninvitedA
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupA, this.leaderA, GroupRole.LEADER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupA, this.memberAn, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupA, this.memberBinh, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupA, this.memberDung, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupA, this.memberDang, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupA, this.memberSameNameFirst, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupA, this.memberSameNameSecond, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupA, this.uninvitedA, GroupRole.MEMBER));

		// Nhóm B: leaderBOnly, đồng thời có cả leaderA và memberAn để kiểm chứng cô lập dữ liệu chéo nhóm
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupB, this.leaderBOnly, GroupRole.LEADER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupB, this.leaderA, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupB, this.memberAn, GroupRole.MEMBER));
	}

	@AfterEach
	void cleanUp() {
		this.mutableClock.setInstant(FIXED_NOW);
		deleteAllData();
	}

	private void deleteAllData() {
		this.jdbcTemplate.update("DELETE FROM notifications");
		this.meetingRepository.deleteAllInBatch();
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	@Test
	void detectsPartialContainmentAndExactOverlapsWhileIgnoringTouchingBoundariesAndDisjointRanges() throws Exception {
		// Cuộc họp chuẩn CONFIRMED: [02:00, 03:00) UTC ngày 2026-11-28 cho memberAn
		SeededMeeting baseConfirmed = insertConfirmedMeeting(this.groupAId, this.leaderA.getId(), "Họp cố định",
				List.of(this.memberAn.getId()),
				slotRange("2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z"), List.of());

		// Kiểm tra qua API 1: gửi 8 khung không theo thứ tự thời gian để xác nhận cả slotIndex và quy tắc giao nửa mở
		String body = """
				{
				  "invitedUserIds": [%d],
				  "timeSlots": [
				    { "startTime": "2026-11-28T03:00:00Z", "endTime": "2026-11-28T04:00:00Z" },
				    { "startTime": "2026-11-28T01:00:00Z", "endTime": "2026-11-28T02:00:00Z" },
				    { "startTime": "2026-11-28T01:30:00Z", "endTime": "2026-11-28T02:30:00Z" },
				    { "startTime": "2026-11-28T02:30:00Z", "endTime": "2026-11-28T03:30:00Z" },
				    { "startTime": "2026-11-28T01:00:00Z", "endTime": "2026-11-28T04:00:00Z" },
				    { "startTime": "2026-11-28T02:15:00Z", "endTime": "2026-11-28T02:45:00Z" },
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" },
				    { "startTime": "2026-11-28T05:00:00Z", "endTime": "2026-11-28T06:00:00Z" }
				  ]
				}
				""".formatted(this.memberAn.getId());

		this.mockMvc.perform(checkConflicts(this.groupAId, this.memberBinh, body))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.*", hasSize(2)))
			.andExpect(jsonPath("$.hasConflicts").value(true))
			.andExpect(jsonPath("$.timeSlots", hasSize(8)))
			// 0: chạm biên sau [03:00, 04:00) -> không trùng
			.andExpect(jsonPath("$.timeSlots[0].slotIndex").value(0))
			.andExpect(jsonPath("$.timeSlots[0].hasConflict").value(false))
			.andExpect(jsonPath("$.timeSlots[0].conflicts", empty()))
			// 1: chạm biên trước [01:00, 02:00) -> không trùng
			.andExpect(jsonPath("$.timeSlots[1].slotIndex").value(1))
			.andExpect(jsonPath("$.timeSlots[1].hasConflict").value(false))
			.andExpect(jsonPath("$.timeSlots[1].conflicts", empty()))
			// 2..6: giao trái, giao phải, bao trùm ngoài, nằm trong, trùng khít -> đều trùng
			.andExpect(jsonPath("$.timeSlots[2].slotIndex").value(2))
			.andExpect(jsonPath("$.timeSlots[2].hasConflict").value(true))
			.andExpect(jsonPath("$.timeSlots[2].conflicts[0].conflictingMeetingId").value(baseConfirmed.id()))
			.andExpect(jsonPath("$.timeSlots[3].hasConflict").value(true))
			.andExpect(jsonPath("$.timeSlots[4].hasConflict").value(true))
			.andExpect(jsonPath("$.timeSlots[5].hasConflict").value(true))
			.andExpect(jsonPath("$.timeSlots[6].hasConflict").value(true))
			// 7: rời nhau -> không trùng
			.andExpect(jsonPath("$.timeSlots[7].slotIndex").value(7))
			.andExpect(jsonPath("$.timeSlots[7].hasConflict").value(false))
			.andExpect(jsonPath("$.timeSlots[7].conflicts", empty()));

		// Kiểm chứng tương tự trên API 2 với cuộc họp VOTING chứa cùng các khung giờ
		SeededMeeting targetVoting = insertVotingMeeting(this.groupAId, this.leaderA.getId(), "Họp đang xét",
				List.of(this.memberAn.getId()),
				List.of(
						slotRange("2026-11-28T03:00:00Z", "2026-11-28T04:00:00Z"),
						slotRange("2026-11-28T01:00:00Z", "2026-11-28T02:00:00Z"),
						slotRange("2026-11-28T01:30:00Z", "2026-11-28T02:30:00Z"),
						slotRange("2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z")));

		// Thứ tự trả về ở API 2 phải theo startTime ↑, endTime ↑, slotId ↑
		this.mockMvc.perform(getMeetingConflicts(this.groupAId, targetVoting.id(), this.uninvitedA))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.meetingId").value(targetVoting.id()))
			.andExpect(jsonPath("$.status").value("VOTING"))
			.andExpect(jsonPath("$.hasConflicts").value(true))
			.andExpect(jsonPath("$.timeSlots", hasSize(4)))
			// 01:00..02:00 chạm biên trước -> false
			.andExpect(jsonPath("$.timeSlots[0].slotId").value(targetVoting.slotIds().get(1)))
			.andExpect(jsonPath("$.timeSlots[0].hasConflict").value(false))
			// 01:30..02:30 giao trái -> true
			.andExpect(jsonPath("$.timeSlots[1].slotId").value(targetVoting.slotIds().get(2)))
			.andExpect(jsonPath("$.timeSlots[1].hasConflict").value(true))
			// 02:00..03:00 trùng khít -> true
			.andExpect(jsonPath("$.timeSlots[2].slotId").value(targetVoting.slotIds().get(3)))
			.andExpect(jsonPath("$.timeSlots[2].hasConflict").value(true))
			// 03:00..04:00 chạm biên sau -> false
			.andExpect(jsonPath("$.timeSlots[3].slotId").value(targetVoting.slotIds().get(0)))
			.andExpect(jsonPath("$.timeSlots[3].hasConflict").value(false));
	}

	@Test
	void returnsExactFiveFieldsAndSortsMultipleConflictsStablyByStartEndVietnameseNameUserIdAndMeetingId()
			throws Exception {
		// 1) Hai cuộc họp trùng khít [02:00, 03:00) cho cùng memberSameNameFirst -> sắp theo conflictingMeetingId ↑
		SeededMeeting mSameLow = insertConfirmedMeeting(this.groupAId, this.leaderA.getId(), "Họp trùng ID nhỏ",
				List.of(this.memberSameNameFirst.getId(), this.memberSameNameSecond.getId(), this.memberDung.getId(),
						this.memberDang.getId()),
				slotRange("2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z"), List.of());
		SeededMeeting mSameHigh = insertConfirmedMeeting(this.groupAId, this.leaderA.getId(), "Họp trùng ID lớn",
				List.of(this.memberSameNameFirst.getId()),
				slotRange("2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z"), List.of());
		// 2) Cùng confirmedStartTime nhưng confirmedEndTime dài hơn -> đứng sau
		SeededMeeting mLongerEnd = insertConfirmedMeeting(this.groupAId, this.leaderA.getId(), "Họp kéo dài",
				List.of(this.memberAn.getId()),
				slotRange("2026-11-28T02:00:00Z", "2026-11-28T04:00:00Z"), List.of());
		// 3) confirmedStartTime muộn hơn -> đứng cuối cùng
		SeededMeeting mLaterStart = insertConfirmedMeeting(this.groupAId, this.leaderA.getId(), "Họp bắt đầu sau",
				List.of(this.memberAn.getId()),
				slotRange("2026-11-28T02:30:00Z", "2026-11-28T03:30:00Z"), List.of());

		String body = """
				{
				  "invitedUserIds": [%d, %d, %d, %d, %d, %d],
				  "timeSlots": [
				    { "startTime": "2026-11-28T09:00:00+07:00", "endTime": "2026-11-28T11:00:00+07:00" }
				  ]
				}
				""".formatted(this.memberDang.getId(), this.memberDung.getId(), this.memberSameNameSecond.getId(),
				this.memberSameNameFirst.getId(), this.memberAn.getId(), this.memberAn.getId());

		// Kỳ vọng thứ tự (mSameLow có 4 người cùng [02:00, 03:00), mSameHigh có sameNameFirst cũng [02:00, 03:00)):
		// 1. Dũng Văn Hùng (mSameLow)
		// 2. Đặng Văn Hùng (mSameLow) -- chuẩn tiếng Việt: "D" trước "Đ"
		// 3. Phạm Anh id nhỏ (mSameLow)
		// 4. Phạm Anh id nhỏ (mSameHigh) -- cùng start, end, fullName, user.id -> meetingId ↑
		// 5. Phạm Anh id lớn (mSameLow)
		// 6. Lê Hoàng An (mLongerEnd) -- end 04:00 > 03:00
		// 7. Lê Hoàng An (mLaterStart) -- start 02:30 > 02:00
		this.mockMvc.perform(checkConflicts(this.groupAId, this.leaderA, body))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasConflicts").value(true))
			.andExpect(jsonPath("$.timeSlots[0].startTime").value("2026-11-28T02:00:00Z"))
			.andExpect(jsonPath("$.timeSlots[0].endTime").value("2026-11-28T04:00:00Z"))
			.andExpect(jsonPath("$.timeSlots[0].conflicts", hasSize(7)))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[0].*", hasSize(5)))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[0].confirmedStartTime", matchesPattern(ISO_UTC_SECONDS)))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[0].confirmedEndTime", matchesPattern(ISO_UTC_SECONDS)))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[0].user.*", hasSize(2)))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[0].user.id").value(this.memberDung.getId()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[0].user.fullName").value("Dũng Văn Hùng"))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[0].conflictingMeetingId").value(mSameLow.id()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[0].conflictingMeetingTitle").value("Họp trùng ID nhỏ"))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[1].user.id").value(this.memberDang.getId()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[1].conflictingMeetingId").value(mSameLow.id()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[2].user.id").value(this.memberSameNameFirst.getId()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[2].conflictingMeetingId").value(mSameLow.id()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[3].user.id").value(this.memberSameNameFirst.getId()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[3].conflictingMeetingId").value(mSameHigh.id()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[4].user.id").value(this.memberSameNameSecond.getId()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[4].conflictingMeetingId").value(mSameLow.id()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[5].user.id").value(this.memberAn.getId()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[5].conflictingMeetingId").value(mLongerEnd.id()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[6].user.id").value(this.memberAn.getId()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[6].conflictingMeetingId").value(mLaterStart.id()));
	}

	@Test
	void isolatesConflictsStrictlyToSameGroupAndNeverLeaksOtherGroupMeetings() throws Exception {
		// Nhóm B có cuộc họp CONFIRMED giao giờ cho cả leaderA lẫn memberAn (người gọi cũng thuộc cả 2 nhóm)
		SeededMeeting groupBMeeting = insertConfirmedMeeting(this.groupBId, this.leaderBOnly.getId(),
				"Họp bí mật nhóm B", List.of(this.leaderA.getId(), this.memberAn.getId()),
				slotRange("2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z"), List.of());

		// Nhóm A có cuộc họp CONFIRMED khác ở khung sau
		SeededMeeting groupAMeeting = insertConfirmedMeeting(this.groupAId, this.leaderA.getId(), "Họp nhóm A",
				List.of(this.memberAn.getId()),
				slotRange("2026-11-28T04:00:00Z", "2026-11-28T05:00:00Z"), List.of());

		String checkBody = """
				{
				  "invitedUserIds": [%d],
				  "timeSlots": [
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" },
				    { "startTime": "2026-11-28T04:00:00Z", "endTime": "2026-11-28T05:00:00Z" }
				  ]
				}
				""".formatted(this.memberAn.getId());

		String api1Json = this.mockMvc.perform(checkConflicts(this.groupAId, this.leaderA, checkBody))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasConflicts").value(true))
			.andExpect(jsonPath("$.timeSlots[0].hasConflict").value(false))
			.andExpect(jsonPath("$.timeSlots[0].conflicts", empty()))
			.andExpect(jsonPath("$.timeSlots[1].hasConflict").value(true))
			.andExpect(jsonPath("$.timeSlots[1].conflicts", hasSize(1)))
			.andExpect(jsonPath("$.timeSlots[1].conflicts[0].conflictingMeetingId").value(groupAMeeting.id()))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(api1Json).doesNotContain("Họp bí mật nhóm B");
		assertThat(api1Json).doesNotContain("\"conflictingMeetingId\":" + groupBMeeting.id());

		SeededMeeting votingA = insertVotingMeeting(this.groupAId, this.leaderA.getId(), "Họp đang xét A",
				List.of(this.leaderA.getId(), this.memberAn.getId()),
				List.of(slotRange("2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z")));

		String api2Json = this.mockMvc.perform(getMeetingConflicts(this.groupAId, votingA.id(), this.leaderA))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasConflicts").value(false))
			.andExpect(jsonPath("$.timeSlots[0].hasConflict").value(false))
			.andExpect(jsonPath("$.timeSlots[0].conflicts", empty()))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(api2Json).doesNotContain("Họp bí mật nhóm B");
		assertThat(api2Json).doesNotContain("\"conflictingMeetingId\":" + groupBMeeting.id());
	}

	@Test
	void ignoresVotingMeetingsAndConfirmedMeetingsEndingAtOrBeforeClockNowWhileDetectingOngoingOnes() throws Exception {
		// FIXED_NOW = 2026-11-26T07:00:00Z
		// 1. Cuộc họp VOTING giao khung đang xét -> không trùng
		insertVotingMeeting(this.groupAId, this.leaderA.getId(), "Họp đang bình chọn",
				List.of(this.memberAn.getId()),
				List.of(slotRange("2026-11-26T07:00:00Z", "2026-11-26T09:00:00Z")));
		// 2. Cuộc họp CONFIRMED kết thúc đúng biên now (07:00:00Z) -> không trùng
		insertConfirmedMeeting(this.groupAId, this.leaderA.getId(), "Họp kết thúc đúng now",
				List.of(this.memberAn.getId()),
				slotRange("2026-11-26T06:00:00Z", "2026-11-26T07:00:00Z"), List.of());
		// 3. Cuộc họp CONFIRMED đang diễn ra (06:30..07:30) -> CÓ trùng
		SeededMeeting ongoing = insertConfirmedMeeting(this.groupAId, this.leaderA.getId(), "Họp đang diễn ra",
				List.of(this.memberAn.getId()),
				slotRange("2026-11-26T06:30:00Z", "2026-11-26T07:30:00Z"), List.of());

		SeededMeeting targetVoting = insertVotingMeeting(this.groupAId, this.leaderA.getId(), "Họp cần kiểm tra",
				List.of(this.memberAn.getId()),
				List.of(
						slotRange("2026-11-26T05:00:00Z", "2026-11-26T06:30:00Z"),
						slotRange("2026-11-26T06:00:00Z", "2026-11-26T07:00:00Z"),
						slotRange("2026-11-26T06:45:00Z", "2026-11-26T08:00:00Z")));

		this.mockMvc.perform(getMeetingConflicts(this.groupAId, targetVoting.id(), this.leaderA))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasConflicts").value(true))
			.andExpect(jsonPath("$.timeSlots", hasSize(3)))
			// Khung đã kết thúc trước now -> false
			.andExpect(jsonPath("$.timeSlots[0].hasConflict").value(false))
			// Khung kết thúc đúng bằng now -> false
			.andExpect(jsonPath("$.timeSlots[1].hasConflict").value(false))
			// Khung đang diễn ra giao ongoing -> true
			.andExpect(jsonPath("$.timeSlots[2].hasConflict").value(true))
			.andExpect(jsonPath("$.timeSlots[2].conflicts", hasSize(1)))
			.andExpect(jsonPath("$.timeSlots[2].conflicts[0].conflictingMeetingId").value(ongoing.id()));

		// Dịch Clock tới đúng biên confirmedEndTime của ongoing (07:30:00Z) -> không còn báo trùng
		this.mutableClock.setInstant(Instant.parse("2026-11-26T07:30:00Z"));
		this.mockMvc.perform(getMeetingConflicts(this.groupAId, targetVoting.id(), this.leaderA))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasConflicts").value(false))
			.andExpect(jsonPath("$.timeSlots[2].hasConflict").value(false))
			.andExpect(jsonPath("$.timeSlots[2].conflicts", empty()));
	}

	@Test
	void api1AutoIncludesCallerFromJwtHandlesOptionalInviteesAndTimezoneNormalizationWithoutBlockingCreate()
			throws Exception {
		// Cuộc họp CONFIRMED của leaderA tại [02:00, 03:00) UTC ngày 2026-11-28
		SeededMeeting leaderBusy = insertConfirmedMeeting(this.groupAId, this.memberBinh.getId(), "Lịch bận trưởng nhóm",
				List.of(this.leaderA.getId()),
				slotRange("2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z"), List.of());

		// Không truyền invitedUserIds và gửi kèm userId giả mạo -> backend tự lấy leaderA từ JWT
		String omittedInvitees = """
				{
				  "userId": %d,
				  "timeSlots": [
				    { "startTime": "2026-11-28T09:00:00+07:00", "endTime": "2026-11-28T10:00:00+07:00" }
				  ]
				}
				""".formatted(this.memberAn.getId());
		this.mockMvc.perform(checkConflicts(this.groupAId, this.leaderA, omittedInvitees))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasConflicts").value(true))
			.andExpect(jsonPath("$.timeSlots[0].startTime").value("2026-11-28T02:00:00Z"))
			.andExpect(jsonPath("$.timeSlots[0].endTime").value("2026-11-28T03:00:00Z"))
			.andExpect(jsonPath("$.timeSlots[0].conflicts", hasSize(1)))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[0].user.id").value(this.leaderA.getId()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[0].conflictingMeetingId").value(leaderBusy.id()));

		// invitedUserIds: null và [] đều hợp lệ; offset âm (-05:00) quy đổi chuẩn về UTC
		for (String inviteesFragment : List.of("\"invitedUserIds\": null,", "\"invitedUserIds\": [],")) {
			String body = """
					{
					  %s
					  "timeSlots": [
					    { "startTime": "2026-11-27T21:00:00-05:00", "endTime": "2026-11-27T22:00:00-05:00" }
					  ]
					}
					""".formatted(inviteesFragment);
			this.mockMvc.perform(checkConflicts(this.groupAId, this.leaderA, body))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.hasConflicts").value(true))
				.andExpect(jsonPath("$.timeSlots[0].startTime").value("2026-11-28T02:00:00Z"))
				.andExpect(jsonPath("$.timeSlots[0].endTime").value("2026-11-28T03:00:00Z"));
		}

		// 20 khung giờ hợp lệ (kèm hai khung giao nhau một phần) vẫn trả 200 OK
		String twentyOverlappingSlots = IntStream.range(0, 20)
			.mapToObj((i) -> "{\"startTime\":\"2026-11-28T%02d:00:00Z\",\"endTime\":\"2026-11-28T%02d:45:00Z\"}"
				.formatted(i, i + 1))
			.collect(Collectors.joining(","));
		this.mockMvc.perform(checkConflicts(this.groupAId, this.memberBinh,
				"{\"timeSlots\":[" + twentyOverlappingSlots + "]}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasConflicts").value(false))
			.andExpect(jsonPath("$.timeSlots", hasSize(20)));

		// Cảnh báo mềm KHÔNG chặn cứng thao tác tạo cuộc họp (#27)
		String createBody = """
				{
				  "title": "Vẫn tạo dù trùng lịch",
				  "invitedUserIds": [%d],
				  "timeSlots": [
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" }
				  ]
				}
				""".formatted(this.leaderA.getId());
		this.mockMvc.perform(post("/api/groups/{groupId}/meetings", this.groupAId)
				.header(AUTHORIZATION, bearerTokenOf(this.leaderA))
				.contentType(MediaType.APPLICATION_JSON)
				.content(createBody))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.title").value("Vẫn tạo dù trùng lịch"));
	}

	@Test
	void api2ForConfirmedMeetingOnlyChecksConfirmedSlotExcludesSelfIgnoresRemovedMembersAndNeverBlocksConfirm()
			throws Exception {
		// Cuộc họp A đã chốt ở [02:00, 03:00), nhưng có thêm 1 khung đề xuất cũ [05:00, 06:00)
		SeededMeeting confirmedA = insertConfirmedMeeting(this.groupAId, this.leaderA.getId(), "Họp đã chốt A",
				List.of(this.memberAn.getId(), this.memberBinh.getId()),
				slotRange("2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z"),
				List.of(slotRange("2026-11-28T05:00:00Z", "2026-11-28T06:00:00Z")));

		// Cuộc họp B khác cùng nhóm CONFIRMED trùng với memberAn ở [02:30, 03:30)
		SeededMeeting otherConfirmed = insertConfirmedMeeting(this.groupAId, this.leaderA.getId(), "Họp trùng khác",
				List.of(this.memberAn.getId()),
				slotRange("2026-11-28T02:30:00Z", "2026-11-28T03:30:00Z"), List.of());

		// Cuộc họp C ở khung đề xuất cũ [05:00, 06:00) KHÔNG được báo vì confirmedA chỉ xét confirmedSlotId
		insertConfirmedMeeting(this.groupAId, this.leaderA.getId(), "Họp ở khung cũ",
				List.of(this.memberBinh.getId()),
				slotRange("2026-11-28T05:00:00Z", "2026-11-28T06:00:00Z"), List.of());

		// Không tự trùng chính nó, chỉ trả 1 slot (confirmedSlotId), phát hiện otherConfirmed (cả MEMBER không mời và được mời đều gọi được)
		this.mockMvc.perform(getMeetingConflicts(this.groupAId, confirmedA.id(), this.uninvitedA))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.*", hasSize(4)))
			.andExpect(jsonPath("$.meetingId").value(confirmedA.id()))
			.andExpect(jsonPath("$.status").value("CONFIRMED"))
			.andExpect(jsonPath("$.hasConflicts").value(true))
			.andExpect(jsonPath("$.timeSlots", hasSize(1)))
			.andExpect(jsonPath("$.timeSlots[0].slotId").value(confirmedA.slotIds().getFirst()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts", hasSize(1)))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[0].user.id").value(this.memberAn.getId()))
			.andExpect(jsonPath("$.timeSlots[0].conflicts[0].conflictingMeetingId").value(otherConfirmed.id()));
		this.mockMvc.perform(getMeetingConflicts(this.groupAId, confirmedA.id(), this.memberAn))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasConflicts").value(true));

		// Kiểm tra mốc kết thúc của cuộc họp CONFIRMED khi memberAn vẫn còn trong nhóm và otherConfirmed (02:30..03:30) vẫn hoạt động
		for (Instant endedOrBoundaryNow : List.of(
				Instant.parse("2026-11-28T03:00:00Z"),
				Instant.parse("2026-11-28T03:15:00Z"))) {
			this.mutableClock.setInstant(endedOrBoundaryNow);
			this.mockMvc.perform(getMeetingConflicts(this.groupAId, confirmedA.id(), this.leaderA))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CONFIRMED"))
				.andExpect(jsonPath("$.hasConflicts").value(false))
				.andExpect(jsonPath("$.timeSlots", hasSize(1)))
				.andExpect(jsonPath("$.timeSlots[0].slotId").value(confirmedA.slotIds().getFirst()))
				.andExpect(jsonPath("$.timeSlots[0].hasConflict").value(false))
				.andExpect(jsonPath("$.timeSlots[0].conflicts", empty()));
		}

		// Đặt lại Clock về FIXED_NOW rồi loại memberAn khỏi nhóm A (#14) -> không còn bị tính trùng lịch
		this.mutableClock.setInstant(FIXED_NOW);
		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.groupAId, this.memberAn.getId());
		this.mockMvc.perform(getMeetingConflicts(this.groupAId, confirmedA.id(), this.leaderA))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasConflicts").value(false))
			.andExpect(jsonPath("$.timeSlots[0].hasConflict").value(false))
			.andExpect(jsonPath("$.timeSlots[0].conflicts", empty()));

		// Loại luôn memberBinh -> toàn bộ participants đều đã rời nhóm, không lỗi IN ()
		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.groupAId, this.memberBinh.getId());
		this.mockMvc.perform(getMeetingConflicts(this.groupAId, confirmedA.id(), this.leaderA))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasConflicts").value(false))
			.andExpect(jsonPath("$.timeSlots", hasSize(1)));

		// Cảnh báo mềm KHÔNG chặn cứng thao tác chốt lịch (#30)
		SeededMeeting votingToConfirm = insertVotingMeeting(this.groupAId, this.leaderA.getId(), "Họp sẽ chốt dù trùng",
				List.of(this.leaderA.getId()),
				List.of(slotRange("2026-11-29T02:00:00Z", "2026-11-29T03:00:00Z")));
		insertConfirmedMeeting(this.groupAId, this.leaderA.getId(), "Họp đang chiếm giờ",
				List.of(this.leaderA.getId()),
				slotRange("2026-11-29T02:00:00Z", "2026-11-29T03:00:00Z"), List.of());

		this.mockMvc.perform(getMeetingConflicts(this.groupAId, votingToConfirm.id(), this.leaderA))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasConflicts").value(true));

		this.mockMvc.perform(post("/api/groups/{groupId}/meetings/{meetingId}/confirm",
				this.groupAId, votingToConfirm.id())
				.header(AUTHORIZATION, bearerTokenOf(this.leaderA))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"confirmedSlotId\":" + votingToConfirm.slotIds().getFirst() + "}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CONFIRMED"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidApi1Payloads")
	void api1RejectsInvalidValidationFieldsWith400ValidationError(String scenario, String body, String expectedField)
			throws Exception {
		this.mockMvc.perform(checkConflicts(this.groupAId, this.leaderA, body))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.status").value(400))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[0].field").value(expectedField))
			.andExpect(jsonPath("$.errors[0].message", not(blankOrNullString())));
	}

	static Stream<Arguments> invalidApi1Payloads() {
		String validSlot = "{\"startTime\":\"2026-11-28T02:00:00Z\",\"endTime\":\"2026-11-28T03:00:00Z\"}";
		String twentyOneSlots = IntStream.range(0, 21)
			.mapToObj((i) -> "{\"startTime\":\"2026-11-28T%02d:00:00Z\",\"endTime\":\"2026-11-28T%02d:30:00Z\"}"
				.formatted(i, i))
			.collect(Collectors.joining(","));

		return Stream.of(
				arguments("invitedUserIds chứa null",
						"{\"invitedUserIds\":[2,null],\"timeSlots\":[" + validSlot + "]}", "invitedUserIds[1]"),
				arguments("timeSlots rỗng", "{\"timeSlots\":[]}", "timeSlots"),
				arguments("timeSlots là null", "{\"timeSlots\":null}", "timeSlots"),
				arguments("timeSlots quá 20 khung", "{\"timeSlots\":[" + twentyOneSlots + "]}", "timeSlots"),
				arguments("timeSlots chứa null", "{\"timeSlots\":[null]}", "timeSlots[0]"),
				arguments("thiếu startTime", "{\"timeSlots\":[{\"endTime\":\"2026-11-28T03:00:00Z\"}]}",
						"timeSlots[0].startTime"),
				arguments("thiếu endTime", "{\"timeSlots\":[{\"startTime\":\"2026-11-28T02:00:00Z\"}]}",
						"timeSlots[0].endTime"));
	}

	@Test
	void api1EnforcesAllErrorCodesAndExactCheckOrderAndMethodNotAllowed() throws Exception {
		String validBody = """
				{
				  "timeSlots": [
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" }
				  ]
				}
				""";

		// 1. 401 UNAUTHORIZED ưu tiên trước cả groupId sai & JSON hỏng
		assertProblemDetails(post("/api/groups/abc/meeting-conflict-checks")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{khong-phai-json"), 401, "UNAUTHORIZED");
		assertProblemDetails(post("/api/groups/{groupId}/meeting-conflict-checks", this.groupAId)
			.header(AUTHORIZATION, "Bearer token-sai")
			.contentType(MediaType.APPLICATION_JSON)
			.content(validBody), 401, "UNAUTHORIZED");
		assertProblemDetails(post("/api/groups/{groupId}/meeting-conflict-checks", this.groupAId)
			.header(AUTHORIZATION, expiredTokenOf(this.leaderA))
			.contentType(MediaType.APPLICATION_JSON)
			.content(validBody), 401, "UNAUTHORIZED");

		// 2. 400 BAD_REQUEST: JSON hỏng, sai kiểu, thiếu offset, epoch số, groupId không phải số
		assertProblemDetails(checkConflicts(this.groupAId, this.leaderA, "{khong-phai-json"), 400, "BAD_REQUEST");
		assertProblemDetails(checkConflicts(this.groupAId, this.leaderA,
				"{\"invitedUserIds\":[\"1\"],\"timeSlots\":[{\"startTime\":\"2026-11-28T02:00:00Z\",\"endTime\":\"2026-11-28T03:00:00Z\"}]}"),
				400, "BAD_REQUEST");
		assertProblemDetails(checkConflicts(this.groupAId, this.leaderA,
				"{\"invitedUserIds\":[1.5],\"timeSlots\":[{\"startTime\":\"2026-11-28T02:00:00Z\",\"endTime\":\"2026-11-28T03:00:00Z\"}]}"),
				400, "BAD_REQUEST");
		assertProblemDetails(checkConflicts(this.groupAId, this.leaderA,
				"{\"invitedUserIds\":1,\"timeSlots\":[{\"startTime\":\"2026-11-28T02:00:00Z\",\"endTime\":\"2026-11-28T03:00:00Z\"}]}"),
				400, "BAD_REQUEST");
		assertProblemDetails(checkConflicts(this.groupAId, this.leaderA,
				"{\"timeSlots\":[{\"startTime\":\"2026-11-28T09:00:00\",\"endTime\":\"2026-11-28T10:00:00\"}]}"),
				400, "BAD_REQUEST");
		assertProblemDetails(checkConflicts(this.groupAId, this.leaderA,
				"{\"timeSlots\":[{\"startTime\":1890000000,\"endTime\":1890003600}]}"),
				400, "BAD_REQUEST");
		assertProblemDetails(post("/api/groups/abc/meeting-conflict-checks")
			.header(AUTHORIZATION, bearerTokenOf(this.leaderA))
			.contentType(MediaType.APPLICATION_JSON)
			.content(validBody), 400, "BAD_REQUEST");

		// 3. Người ngoài nhóm gửi payload vi phạm @Valid -> ưu tiên 400 VALIDATION_ERROR trước 404
		this.mockMvc.perform(checkConflicts(this.groupAId, this.outsider, "{\"timeSlots\":[]}"))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[0].field").value("timeSlots"));

		// 4. 404 NOT_FOUND (ưu tiên trước 400 INVALID_TIME_SLOT & INVALID_PARTICIPANT)
		String pastAndOutsider = """
				{
				  "invitedUserIds": [%d],
				  "timeSlots": [
				    { "startTime": "2026-11-26T07:00:00Z", "endTime": "2026-11-26T08:00:00Z" }
				  ]
				}
				""".formatted(this.outsider.getId());
		assertProblemDetails(checkConflicts(this.groupAId, this.outsider, pastAndOutsider), 404, "NOT_FOUND");
		assertProblemDetails(checkConflicts(this.groupAId, this.leaderBOnly, validBody), 404, "NOT_FOUND");
		assertProblemDetails(checkConflicts(this.groupBId + 1000L, this.leaderA, validBody), 404, "NOT_FOUND");

		// 5. 400 INVALID_TIME_SLOT ưu tiên trước 400 INVALID_PARTICIPANT
		assertProblemDetails(checkConflicts(this.groupAId, this.leaderA, pastAndOutsider), 400, "INVALID_TIME_SLOT");
		assertProblemDetails(checkConflicts(this.groupAId, this.leaderA,
				"{\"timeSlots\":[{\"startTime\":\"2026-11-28T05:00:00Z\",\"endTime\":\"2026-11-28T05:00:00Z\"}]}"),
				400, "INVALID_TIME_SLOT");
		assertProblemDetails(checkConflicts(this.groupAId, this.leaderA, """
				{
				  "timeSlots": [
				    { "startTime": "2026-11-28T09:00:00+07:00", "endTime": "2026-11-28T10:00:00+07:00" },
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" }
				  ]
				}
				"""), 400, "INVALID_TIME_SLOT");

		// 6. 400 INVALID_PARTICIPANT (ID không tồn tại & thành viên chỉ thuộc nhóm B)
		assertProblemDetails(checkConflicts(this.groupAId, this.leaderA, """
				{
				  "invitedUserIds": [%d],
				  "timeSlots": [
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" }
				  ]
				}
				""".formatted(this.leaderBOnly.getId())), 400, "INVALID_PARTICIPANT");
		assertProblemDetails(checkConflicts(this.groupAId, this.leaderA, """
				{
				  "invitedUserIds": [999999],
				  "timeSlots": [
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" }
				  ]
				}
				"""), 400, "INVALID_PARTICIPANT");

		// 7. 405 METHOD_NOT_ALLOWED
		assertProblemDetails(get("/api/groups/{groupId}/meeting-conflict-checks", this.groupAId)
			.header(AUTHORIZATION, bearerTokenOf(this.leaderA)), 405, "METHOD_NOT_ALLOWED");
		assertProblemDetails(delete("/api/groups/{groupId}/meeting-conflict-checks", this.groupAId)
			.header(AUTHORIZATION, bearerTokenOf(this.leaderA)), 405, "METHOD_NOT_ALLOWED");
	}

	@Test
	void api2EnforcesAllErrorCodesAndExactCheckOrderAndMethodNotAllowed() throws Exception {
		SeededMeeting meetingB = insertVotingMeeting(this.groupBId, this.leaderBOnly.getId(), "Họp nhóm B",
				List.of(this.leaderBOnly.getId()),
				List.of(slotRange("2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z")));
		SeededMeeting meetingA = insertVotingMeeting(this.groupAId, this.leaderA.getId(), "Họp nhóm A",
				List.of(this.leaderA.getId()),
				List.of(slotRange("2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z")));

		// 1. 401 UNAUTHORIZED ưu tiên trước cả groupId/meetingId sai
		assertProblemDetails(get("/api/groups/abc/meetings/xyz/conflicts"), 401, "UNAUTHORIZED");
		assertProblemDetails(get("/api/groups/{groupId}/meetings/{meetingId}/conflicts", this.groupAId, meetingA.id())
			.header(AUTHORIZATION, "Bearer token-sai"), 401, "UNAUTHORIZED");
		assertProblemDetails(get("/api/groups/{groupId}/meetings/{meetingId}/conflicts", this.groupAId, meetingA.id())
			.header(AUTHORIZATION, expiredTokenOf(this.leaderA)), 401, "UNAUTHORIZED");

		// 2. 400 BAD_REQUEST cho groupId hoặc meetingId không phải số
		assertProblemDetails(get("/api/groups/abc/meetings/{meetingId}/conflicts", meetingA.id())
			.header(AUTHORIZATION, bearerTokenOf(this.outsider)), 400, "BAD_REQUEST");
		assertProblemDetails(get("/api/groups/{groupId}/meetings/xyz/conflicts", this.groupAId)
			.header(AUTHORIZATION, bearerTokenOf(this.outsider)), 400, "BAD_REQUEST");

		// 3. 404 NOT_FOUND: người ngoài, thành viên nhóm B, nhóm không tồn tại, meeting không tồn tại, meeting nhóm khác
		assertProblemDetails(getMeetingConflicts(this.groupAId, meetingA.id(), this.outsider), 404, "NOT_FOUND");
		assertProblemDetails(getMeetingConflicts(this.groupAId, meetingA.id(), this.leaderBOnly), 404, "NOT_FOUND");
		assertProblemDetails(getMeetingConflicts(this.groupBId + 1000L, meetingA.id(), this.leaderA), 404, "NOT_FOUND");
		assertProblemDetails(getMeetingConflicts(this.groupAId, meetingB.id() + 1000L, this.leaderA), 404, "NOT_FOUND");
		assertProblemDetails(getMeetingConflicts(this.groupAId, meetingB.id(), this.leaderA), 404, "NOT_FOUND");

		// 4. 405 METHOD_NOT_ALLOWED
		assertProblemDetails(post("/api/groups/{groupId}/meetings/{meetingId}/conflicts", this.groupAId, meetingA.id())
			.header(AUTHORIZATION, bearerTokenOf(this.leaderA)), 405, "METHOD_NOT_ALLOWED");
		assertProblemDetails(delete("/api/groups/{groupId}/meetings/{meetingId}/conflicts", this.groupAId, meetingA.id())
			.header(AUTHORIZATION, bearerTokenOf(this.leaderA)), 405, "METHOD_NOT_ALLOWED");
	}

	private SeededMeeting insertVotingMeeting(long groupId, long creatorId, String title, List<Long> participantIds,
			List<SlotRange> slots) {
		Long meetingId = this.jdbcTemplate.queryForObject("""
				INSERT INTO meetings (group_id, creator_id, title, description, external_link, status,
					confirmed_slot_id, created_at, updated_at)
				VALUES (?, ?, ?, NULL, NULL, 'VOTING', NULL, ?, ?)
				RETURNING id""", Long.class, groupId, creatorId, title,
				Timestamp.from(FIXED_NOW), Timestamp.from(FIXED_NOW));
		List<Long> slotIds = insertSlots(meetingId, slots);
		insertParticipants(meetingId, participantIds);
		return new SeededMeeting(meetingId, slotIds);
	}

	private SeededMeeting insertConfirmedMeeting(long groupId, long creatorId, String title, List<Long> participantIds,
			SlotRange confirmedSlot, List<SlotRange> otherSlots) {
		Long meetingId = this.jdbcTemplate.queryForObject("""
				INSERT INTO meetings (group_id, creator_id, title, description, external_link, status,
					confirmed_slot_id, created_at, updated_at)
				VALUES (?, ?, ?, NULL, NULL, 'VOTING', NULL, ?, ?)
				RETURNING id""", Long.class, groupId, creatorId, title,
				Timestamp.from(FIXED_NOW), Timestamp.from(FIXED_NOW));
		List<SlotRange> allSlots = new ArrayList<>(1 + otherSlots.size());
		allSlots.add(confirmedSlot);
		allSlots.addAll(otherSlots);
		List<Long> slotIds = insertSlots(meetingId, allSlots);
		this.jdbcTemplate.update("UPDATE meetings SET status = 'CONFIRMED', confirmed_slot_id = ? WHERE id = ?",
				slotIds.getFirst(), meetingId);
		insertParticipants(meetingId, participantIds);
		return new SeededMeeting(meetingId, slotIds);
	}

	private List<Long> insertSlots(long meetingId, List<SlotRange> slots) {
		List<Long> slotIds = new ArrayList<>(slots.size());
		for (SlotRange slot : slots) {
			Long slotId = this.jdbcTemplate.queryForObject("""
					INSERT INTO meeting_time_slots (meeting_id, start_time, end_time)
					VALUES (?, ?, ?)
					RETURNING id""", Long.class, meetingId, Timestamp.from(slot.start()), Timestamp.from(slot.end()));
			slotIds.add(slotId);
		}
		return slotIds;
	}

	private void insertParticipants(long meetingId, List<Long> participantIds) {
		for (Long userId : participantIds) {
			this.jdbcTemplate.update("INSERT INTO meeting_participants (meeting_id, user_id) VALUES (?, ?)",
					meetingId, userId);
		}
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

	private MockHttpServletRequestBuilder checkConflicts(long groupId, User caller, String body) {
		return post("/api/groups/{groupId}/meeting-conflict-checks", groupId)
			.header(AUTHORIZATION, bearerTokenOf(caller))
			.contentType(MediaType.APPLICATION_JSON)
			.content(body);
	}

	private MockHttpServletRequestBuilder getMeetingConflicts(long groupId, long meetingId, User caller) {
		return get("/api/groups/{groupId}/meetings/{meetingId}/conflicts", groupId, meetingId)
			.header(AUTHORIZATION, bearerTokenOf(caller));
	}

	private String bearerTokenOf(User user) {
		return "Bearer " + this.jwtTokenService.issueAccessToken(user).getTokenValue();
	}

	private String expiredTokenOf(User user) {
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.subject(user.getId().toString())
			.issuedAt(now.minus(Duration.ofHours(2)))
			.expiresAt(now.minus(Duration.ofHours(1)))
			.build();
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		return "Bearer " + this.jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

	private static SlotRange slotRange(String startIso, String endIso) {
		return new SlotRange(Instant.parse(startIso), Instant.parse(endIso));
	}

	private record SlotRange(Instant start, Instant end) {

	}

	private record SeededMeeting(Long id, List<Long> slotIds) {

	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ClockConfig {

		@Bean
		@Primary
		MutableClock testClock() {
			return new MutableClock(FIXED_NOW, ZoneOffset.UTC);
		}

	}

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
