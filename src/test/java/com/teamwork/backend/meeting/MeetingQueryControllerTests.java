package com.teamwork.backend.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.blankOrNullString;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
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
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
 * Xem lịch họp và liên kết họp ({@code GET /api/groups/{groupId}/meetings} và
 * {@code GET /api/groups/{groupId}/meetings/{meetingId}}, UC15, FR-22, #31) với PostgreSQL 17 qua Testcontainers
 * và cấu hình Spring Security thật của ứng dụng.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, MeetingQueryControllerTests.ClockConfig.class })
class MeetingQueryControllerTests {

	private static final TimeZone TEST_TIME_ZONE = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");

	private static final Instant FIXED_NOW = Instant.parse("2026-11-26T07:00:00Z");

	private static final String ISO_UTC_SECONDS = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z";

	private static TimeZone originalTimeZone;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private MutableClock mutableClock;

	@Autowired
	private JwtTokenService jwtTokenService;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Autowired
	private MeetingRepository meetingRepository;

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

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private User leader;

	private User memberAn;

	private User memberBinh;

	private User uninvitedMember;

	private User leaderB;

	private User outsider;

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

		this.leader = this.userRepository.saveAndFlush(new User("Nguyễn Minh Tuấn", "tuan31@example.com", "$2a$10$hash"));
		this.memberAn = this.userRepository.saveAndFlush(new User("Lê Hoàng An", "an31@example.com", "$2a$10$hash"));
		this.memberBinh = this.userRepository.saveAndFlush(new User("Trần Thái Bình", "binh31@example.com", "$2a$10$hash"));
		this.uninvitedMember = this.userRepository
			.saveAndFlush(new User("Phạm Quỳnh Chi", "chi31@example.com", "$2a$10$hash"));
		this.leaderB = this.userRepository.saveAndFlush(new User("Phạm Văn Dũng", "dung31@example.com", "$2a$10$hash"));
		this.outsider = this.userRepository.saveAndFlush(new User("Người Ngoài Nhóm", "ngoai31@example.com", "$2a$10$hash"));

		WorkGroup groupA = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm A", "Nhóm chính"));
		WorkGroup groupB = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm B", "Nhóm khác"));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.leader, GroupRole.LEADER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.memberAn, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.memberBinh, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.uninvitedMember, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupB, this.leaderB, GroupRole.LEADER));
		this.groupAId = groupA.getId();
		this.groupBId = groupB.getId();
	}

	@AfterEach
	void cleanUp() {
		this.mutableClock.setInstant(FIXED_NOW);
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
	void returnsEmptyPageWhenGroupHasNoMeetings() throws Exception {
		this.mockMvc.perform(listMeetings(this.groupAId, this.memberAn))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.*", hasSize(5)))
			.andExpect(jsonPath("$.items", empty()))
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(20))
			.andExpect(jsonPath("$.totalItems").value(0))
			.andExpect(jsonPath("$.totalPages").value(0));
	}

	@ParameterizedTest
	@EnumSource(GroupRole.class)
	void returns15FieldsWithNullValuesAndFiltersDefaultVotingConfirmedUpcomingPastAllWithClockBoundary(GroupRole role)
			throws Exception {
		User caller = (role == GroupRole.LEADER) ? this.leader : this.memberAn;

		// 1. VOTING (không description, không externalLink -> phải trả null, không bỏ trường)
		SeededMeeting voting = insertVotingMeeting(this.groupAId, this.leader.getId(), "Họp bình chọn", null, null,
				FIXED_NOW.minusSeconds(600),
				List.of(this.leader.getId(), this.memberAn.getId(), this.memberBinh.getId()),
				List.of(
						slotRange(FIXED_NOW.plusSeconds(7200), FIXED_NOW.plusSeconds(10800)),
						slotRange(FIXED_NOW.plusSeconds(1800), FIXED_NOW.plusSeconds(5400))));

		// 2. UPCOMING sát biên: endTime = FIXED_NOW + 1s (đang diễn ra), caller đã bình chọn trước khi chốt
		SeededMeeting ongoingUpcoming = insertConfirmedMeeting(this.groupAId, this.leader.getId(), "Họp đang diễn ra",
				"Đang diễn ra", "https://meet.google.com/ongoing", FIXED_NOW.minusSeconds(500),
				List.of(this.leader.getId(), this.memberAn.getId()),
				slotRange(FIXED_NOW.minusSeconds(1800), FIXED_NOW.plusSeconds(1)),
				List.of(slotRange(FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(7200))));
		this.voteRepository
			.saveAndFlush(new MeetingVote(ongoingUpcoming.slotIds().get(0), caller.getId(), FIXED_NOW.minusSeconds(550)));

		// 3. PAST đúng biên: endTime == FIXED_NOW -> thuộc PAST
		SeededMeeting endedAtNowPast = insertConfirmedMeeting(this.groupAId, this.memberAn.getId(), "Họp vừa kết thúc",
				"Đúng ranh giới", "https://zoom.us/j/123456", FIXED_NOW.minusSeconds(400),
				List.of(this.memberAn.getId()),
				slotRange(FIXED_NOW.minusSeconds(3600), FIXED_NOW),
				List.of());

		// 4. Cuộc họp của nhóm B -> không được lọt sang nhóm A
		insertVotingMeeting(this.groupBId, this.leaderB.getId(), "Họp nhóm B", null, null, FIXED_NOW,
				List.of(this.leaderB.getId()),
				List.of(slotRange(FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(7200))));

		// Mặc định (không truyền status) -> trả VOTING + UPCOMING
		this.mockMvc.perform(listMeetings(this.groupAId, caller))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(20))
			.andExpect(jsonPath("$.totalItems").value(2))
			.andExpect(jsonPath("$.totalPages").value(1))
			.andExpect(jsonPath("$.items[*].id", contains(ongoingUpcoming.id().intValue(), voting.id().intValue())))
			.andExpect(jsonPath("$.items[0].*", hasSize(15)))
			.andExpect(jsonPath("$.items[0].id").value(ongoingUpcoming.id()))
			.andExpect(jsonPath("$.items[0].groupId").value(this.groupAId))
			.andExpect(jsonPath("$.items[0].title").value("Họp đang diễn ra"))
			.andExpect(jsonPath("$.items[0].description").value("Đang diễn ra"))
			.andExpect(jsonPath("$.items[0].status").value("CONFIRMED"))
			.andExpect(jsonPath("$.items[0].externalLink").value("https://meet.google.com/ongoing"))
			.andExpect(jsonPath("$.items[0].confirmedStartTime").value(matchesPattern(ISO_UTC_SECONDS)))
			.andExpect(jsonPath("$.items[0].confirmedEndTime").value("2026-11-26T07:00:01Z"))
			.andExpect(jsonPath("$.items[0].creator.id").value(this.leader.getId()))
			.andExpect(jsonPath("$.items[0].creator.fullName").value("Nguyễn Minh Tuấn"))
			.andExpect(jsonPath("$.items[0].totalInvited").value(2))
			.andExpect(jsonPath("$.items[0].totalVoted").value(1))
			.andExpect(jsonPath("$.items[0].hasMyVote").value(true))
			.andExpect(jsonPath("$.items[0].slotCount").value(2))
			.andExpect(jsonPath("$.items[0].isInvited").value(true))
			.andExpect(jsonPath("$.items[0].createdAt").value(matchesPattern(ISO_UTC_SECONDS)))
			.andExpect(jsonPath("$.items[1].*", hasSize(15)))
			.andExpect(jsonPath("$.items[1].description").value(nullValue()))
			.andExpect(jsonPath("$.items[1].externalLink").value(nullValue()))
			.andExpect(jsonPath("$.items[1].confirmedStartTime").value(nullValue()))
			.andExpect(jsonPath("$.items[1].confirmedEndTime").value(nullValue()))
			.andExpect(jsonPath("$.items[1].status").value("VOTING"))
			.andExpect(jsonPath("$.items[1].slotCount").value(2));

		// Lọc từng giá trị cụ thể
		assertIdsForStatus(caller, "VOTING", voting.id());
		assertIdsForStatus(caller, "UPCOMING", ongoingUpcoming.id());
		assertIdsForStatus(caller, "PAST", endedAtNowPast.id());
		assertIdsForStatus(caller, "CONFIRMED", ongoingUpcoming.id(), endedAtNowPast.id());
		assertIdsForStatus(caller, "ALL", ongoingUpcoming.id(), voting.id(), endedAtNowPast.id());

		// Dịch Clock qua ranh giới +1 giây: ongoingUpcoming chuyển từ UPCOMING sang PAST
		this.mutableClock.setInstant(FIXED_NOW.plusSeconds(1));
		assertIdsForStatus(caller, null, voting.id());
		assertIdsForStatus(caller, "UPCOMING");
		assertIdsForStatus(caller, "PAST", ongoingUpcoming.id(), endedAtNowPast.id());
	}

	@Test
	void sortsTwoGroupsStablyAcrossMultiplePagesForAllAndConfirmed() throws Exception {
		// Nhóm 1 (VOTING + UPCOMING): startTime ↑, createdAt ↑, id ↑
		// m1: UPCOMING bắt đầu +1h (chốt slot muộn hơn, tạo slot sớm hơn 10m để kiểm chứng không sort theo MIN slot)
		SeededMeeting m1 = insertConfirmedMeeting(this.groupAId, this.leader.getId(), "M1 UPCOMING +1h", null, null,
				FIXED_NOW.minusSeconds(100), List.of(this.leader.getId()),
				slotRange(FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(7200)),
				List.of(slotRange(FIXED_NOW.plusSeconds(600), FIXED_NOW.plusSeconds(1200))));

		// m2: VOTING có MIN(startTime) = +2h (tạo slot muộn +5h trước, slot sớm +2h sau để kiểm chứng dùng MIN)
		SeededMeeting m2 = insertVotingMeeting(this.groupAId, this.leader.getId(), "M2 VOTING +2h", null, null,
				FIXED_NOW.minusSeconds(200), List.of(this.leader.getId()),
				List.of(
						slotRange(FIXED_NOW.plusSeconds(18000), FIXED_NOW.plusSeconds(21600)),
						slotRange(FIXED_NOW.plusSeconds(7200), FIXED_NOW.plusSeconds(10800))));

		// m3, m4, m5 cùng startTime = +3h; m4 và m5 cùng createdAt sớm hơn m3 để kiểm chứng createdAt ↑ rồi id ↑
		SeededMeeting m3LaterCreated = insertVotingMeeting(this.groupAId, this.leader.getId(), "M3 VOTING +3h late",
				null, null, FIXED_NOW.minusSeconds(50), List.of(this.leader.getId()),
				List.of(slotRange(FIXED_NOW.plusSeconds(10800), FIXED_NOW.plusSeconds(14400))));
		SeededMeeting m4SameCreatedSmallerId = insertConfirmedMeeting(this.groupAId, this.leader.getId(),
				"M4 UPCOMING +3h tie1", null, null, FIXED_NOW.minusSeconds(100), List.of(this.leader.getId()),
				slotRange(FIXED_NOW.plusSeconds(10800), FIXED_NOW.plusSeconds(14400)), List.of());
		SeededMeeting m5SameCreatedLargerId = insertVotingMeeting(this.groupAId, this.leader.getId(),
				"M5 VOTING +3h tie2", null, null, FIXED_NOW.minusSeconds(100), List.of(this.leader.getId()),
				List.of(slotRange(FIXED_NOW.plusSeconds(10800), FIXED_NOW.plusSeconds(14400))));

		// Nhóm 2 (PAST): confirmedStartTime ↓, id ↓
		// p1, p2 cùng confirmedStartTime = -2h -> id ↓ (p2 đứng trước p1)
		SeededMeeting p1SmallerId = insertConfirmedMeeting(this.groupAId, this.leader.getId(), "P1 PAST -2h", null, null,
				FIXED_NOW.minusSeconds(500), List.of(this.leader.getId()),
				slotRange(FIXED_NOW.minusSeconds(7200), FIXED_NOW.minusSeconds(3600)), List.of());
		SeededMeeting p2LargerId = insertConfirmedMeeting(this.groupAId, this.leader.getId(), "P2 PAST -2h", null, null,
				FIXED_NOW.minusSeconds(600), List.of(this.leader.getId()),
				slotRange(FIXED_NOW.minusSeconds(7200), FIXED_NOW.minusSeconds(3600)), List.of());
		// p3 confirmedStartTime = -1h (mới hơn p1, p2 -> đứng đầu Nhóm 2)
		SeededMeeting p3MostRecentPast = insertConfirmedMeeting(this.groupAId, this.leader.getId(), "P3 PAST -1h", null,
				null, FIXED_NOW.minusSeconds(700), List.of(this.leader.getId()),
				slotRange(FIXED_NOW.minusSeconds(3600), FIXED_NOW.minusSeconds(1800)), List.of());

		// Kiểm chứng status=ALL qua 4 trang với size=2 (cắt ngang ranh giới Nhóm 1 -> Nhóm 2 ở trang 2)
		List<Long> allPagedIds = collectAllPagesIds(this.groupAId, this.leader, "ALL", 2, 8, 4);
		assertThat(allPagedIds).containsExactly(
				m1.id(), m2.id(),
				m4SameCreatedSmallerId.id(), m5SameCreatedLargerId.id(),
				m3LaterCreated.id(), p3MostRecentPast.id(),
				p2LargerId.id(), p1SmallerId.id());

		// Kiểm chứng status=CONFIRMED qua 3 trang với size=2 (Nhóm 1 UPCOMING trước Nhóm 2 PAST)
		List<Long> confirmedPagedIds = collectAllPagesIds(this.groupAId, this.leader, "CONFIRMED", 2, 5, 3);
		assertThat(confirmedPagedIds).containsExactly(
				m1.id(), m4SameCreatedSmallerId.id(),
				p3MostRecentPast.id(), p2LargerId.id(),
				p1SmallerId.id());

		// Kiểm chứng status=PAST
		assertIdsForStatus(this.leader, "PAST", p3MostRecentPast.id(), p2LargerId.id(), p1SmallerId.id());

		// Trang vượt quá totalPages và page=Integer.MAX_VALUE -> rỗng, không lỗi 500
		this.mockMvc.perform(listMeetings(this.groupAId, this.leader).queryParam("status", "ALL")
				.queryParam("page", "4")
				.queryParam("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items", empty()))
			.andExpect(jsonPath("$.totalItems").value(8))
			.andExpect(jsonPath("$.totalPages").value(4));

		this.mockMvc.perform(listMeetings(this.groupAId, this.leader).queryParam("status", "ALL")
				.queryParam("page", String.valueOf(Integer.MAX_VALUE))
				.queryParam("size", "100"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items", empty()))
			.andExpect(jsonPath("$.page").value(Integer.MAX_VALUE))
			.andExpect(jsonPath("$.totalItems").value(8))
			.andExpect(jsonPath("$.totalPages").value(1));
	}

	@Test
	void computesVoteStatsInvitedFlagExcludesRemovedMembersAndAvoidsNPlusOne() throws Exception {
		// Tạo 6 cuộc họp để vừa kiểm chứng số liệu bình chọn/rời nhóm vừa đo số SQL không tăng theo N
		SeededMeeting meetingWithCreatorLeft = insertVotingMeeting(this.groupAId, this.memberBinh.getId(),
				"Họp creator sắp rời nhóm", null, null, FIXED_NOW.minusSeconds(300),
				List.of(this.memberBinh.getId(), this.memberAn.getId(), this.leader.getId()),
				List.of(
						slotRange(FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(5400)),
						slotRange(FIXED_NOW.plusSeconds(7200), FIXED_NOW.plusSeconds(9000))));

		// Bình chọn qua API #28: memberAn chọn cả 2 khung, memberBinh chọn 1 khung -> totalVoted = 2
		this.mockMvc.perform(post("/api/groups/{groupId}/meetings/{meetingId}/votes", this.groupAId,
				meetingWithCreatorLeft.id())
				.header(AUTHORIZATION, bearerTokenOf(this.memberAn))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"selectedSlotIds\":[%d,%d]}".formatted(
						meetingWithCreatorLeft.slotIds().get(0), meetingWithCreatorLeft.slotIds().get(1))))
			.andExpect(status().isOk());

		this.mockMvc.perform(post("/api/groups/{groupId}/meetings/{meetingId}/votes", this.groupAId,
				meetingWithCreatorLeft.id())
				.header(AUTHORIZATION, bearerTokenOf(this.memberBinh))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"selectedSlotIds\":[%d]}".formatted(meetingWithCreatorLeft.slotIds().get(0))))
			.andExpect(status().isOk());

		// Trước khi loại memberBinh: totalInvited=3, totalVoted=2, memberAn hasMyVote=true, uninvitedMember isInvited=false
		this.mockMvc.perform(listMeetings(this.groupAId, this.memberAn))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].totalInvited").value(3))
			.andExpect(jsonPath("$.items[0].totalVoted").value(2))
			.andExpect(jsonPath("$.items[0].hasMyVote").value(true))
			.andExpect(jsonPath("$.items[0].isInvited").value(true));

		this.mockMvc.perform(listMeetings(this.groupAId, this.uninvitedMember))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].hasMyVote").value(false))
			.andExpect(jsonPath("$.items[0].isInvited").value(false));

		// memberAn hủy bình chọn qua #28 -> totalVoted=1, hasMyVote=false
		this.mockMvc.perform(post("/api/groups/{groupId}/meetings/{meetingId}/votes", this.groupAId,
				meetingWithCreatorLeft.id())
				.header(AUTHORIZATION, bearerTokenOf(this.memberAn))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"selectedSlotIds\":[]}"))
			.andExpect(status().isOk());

		this.mockMvc.perform(listMeetings(this.groupAId, this.memberAn))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].totalVoted").value(1))
			.andExpect(jsonPath("$.items[0].hasMyVote").value(false));

		// Loại creator (memberBinh) khỏi group_members, giữ nguyên bản ghi lịch sử
		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.groupAId, this.memberBinh.getId());

		// totalInvited giảm còn 2, totalVoted giảm còn 0, nhưng creator vẫn hiển thị Trần Thái Bình
		this.mockMvc.perform(listMeetings(this.groupAId, this.memberAn))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].totalInvited").value(2))
			.andExpect(jsonPath("$.items[0].totalVoted").value(0))
			.andExpect(jsonPath("$.items[0].hasMyVote").value(false))
			.andExpect(jsonPath("$.items[0].creator.id").value(this.memberBinh.getId()))
			.andExpect(jsonPath("$.items[0].creator.fullName").value("Trần Thái Bình"));

		// Thêm 5 cuộc họp nữa để so sánh số SQL statement giữa size=2 và size=6 (chống N+1)
		for (int i = 2; i <= 6; i++) {
			SeededMeeting extra = insertVotingMeeting(this.groupAId, this.leader.getId(), "Họp #" + i, null, null,
					FIXED_NOW.minusSeconds(200 - i), List.of(this.leader.getId(), this.memberAn.getId()),
					List.of(slotRange(FIXED_NOW.plusSeconds(3600L * i), FIXED_NOW.plusSeconds(3600L * i + 1800))));
			this.voteRepository.saveAndFlush(new MeetingVote(extra.slotIds().get(0), this.leader.getId(), FIXED_NOW));
		}

		// Làm ấm truy vấn trước khi đo
		this.mockMvc.perform(listMeetings(this.groupAId, this.memberAn).queryParam("size", "2"))
			.andExpect(status().isOk());

		long statementsForTwoItems = countPreparedStatements(() ->
			this.mockMvc.perform(listMeetings(this.groupAId, this.memberAn).queryParam("size", "2"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items", hasSize(2))));
		long statementsForSixItems = countPreparedStatements(() ->
			this.mockMvc.perform(listMeetings(this.groupAId, this.memberAn).queryParam("size", "6"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items", hasSize(6))));

		assertThat(statementsForSixItems).isEqualTo(statementsForTwoItems);
	}

	@Test
	void returnsMeetingDetailForVotingAndConfirmedAndKeepsCreatorWhenCreatorLeftGroup() throws Exception {
		// Thêm người trùng tên với memberAn để kiểm chứng tie-breaker id ↑ ở participants
		User sameNameAn = this.userRepository.saveAndFlush(new User("Lê Hoàng An", "an2-31@example.com", "$2a$10$hash"));
		WorkGroup groupA = this.workGroupRepository.findById(this.groupAId).orElseThrow();
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, sameNameAn, GroupRole.MEMBER));

		// 1. Cuộc họp VOTING, tạo slot muộn trước để kiểm chứng sắp xếp slot theo startTime ↑, endTime ↑, id ↑
		SeededMeeting voting = insertVotingMeeting(this.groupAId, this.leader.getId(), "Họp đang bình chọn",
				"Nội dung thảo luận", null, FIXED_NOW,
				List.of(this.leader.getId(), this.memberAn.getId(), sameNameAn.getId(), this.memberBinh.getId()),
				List.of(
						slotRange(Instant.parse("2026-11-28T07:00:00Z"), Instant.parse("2026-11-28T08:00:00Z")),
						slotRange(Instant.parse("2026-11-28T02:00:00Z"), Instant.parse("2026-11-28T04:00:00Z")),
						slotRange(Instant.parse("2026-11-28T02:00:00Z"), Instant.parse("2026-11-28T03:00:00Z"))));

		this.mockMvc.perform(getMeetingDetail(this.groupAId, voting.id(), this.memberAn))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.*", hasSize(16)))
			.andExpect(jsonPath("$.id").value(voting.id()))
			.andExpect(jsonPath("$.groupId").value(this.groupAId))
			.andExpect(jsonPath("$.title").value("Họp đang bình chọn"))
			.andExpect(jsonPath("$.description").value("Nội dung thảo luận"))
			.andExpect(jsonPath("$.externalLink").value(nullValue()))
			.andExpect(jsonPath("$.status").value("VOTING"))
			.andExpect(jsonPath("$.confirmedSlotId").value(nullValue()))
			.andExpect(jsonPath("$.confirmedStartTime").value(nullValue()))
			.andExpect(jsonPath("$.confirmedEndTime").value(nullValue()))
			.andExpect(jsonPath("$.creator.id").value(this.leader.getId()))
			.andExpect(jsonPath("$.creator.fullName").value("Nguyễn Minh Tuấn"))
			.andExpect(jsonPath("$.isInvited").value(true))
			.andExpect(jsonPath("$.totalInvited").value(4))
			.andExpect(jsonPath("$.participants[*].id", contains(
					this.memberAn.getId().intValue(),
					sameNameAn.getId().intValue(),
					this.leader.getId().intValue(),
					this.memberBinh.getId().intValue())))
			.andExpect(jsonPath("$.timeSlots[*].id", contains(
					voting.slotIds().get(2).intValue(),
					voting.slotIds().get(1).intValue(),
					voting.slotIds().get(0).intValue())))
			.andExpect(jsonPath("$.createdAt").value(matchesPattern(ISO_UTC_SECONDS)))
			.andExpect(jsonPath("$.updatedAt").value(matchesPattern(ISO_UTC_SECONDS)));

		// Thành viên không được mời vẫn xem được chi tiết với isInvited=false
		this.mockMvc.perform(getMeetingDetail(this.groupAId, voting.id(), this.uninvitedMember))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.isInvited").value(false))
			.andExpect(jsonPath("$.totalInvited").value(4));

		// 2. Cuộc họp CONFIRMED (creator là memberBinh đã rời nhóm -> creator vẫn giữ, participants/totalInvited loại creator)
		SeededMeeting confirmed = insertConfirmedMeeting(this.groupAId, this.memberBinh.getId(), "Họp đã chốt lịch",
				null, "https://meet.google.com/cnpm-progress-sync", FIXED_NOW,
				List.of(this.memberBinh.getId(), this.memberAn.getId(), this.leader.getId()),
				slotRange(Instant.parse("2026-11-29T02:00:00Z"), Instant.parse("2026-11-29T03:30:00Z")),
				List.of(slotRange(Instant.parse("2026-11-28T02:00:00Z"), Instant.parse("2026-11-28T03:00:00Z"))));

		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.groupAId, this.memberBinh.getId());

		this.mockMvc.perform(getMeetingDetail(this.groupAId, confirmed.id(), this.leader))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.*", hasSize(16)))
			.andExpect(jsonPath("$.status").value("CONFIRMED"))
			.andExpect(jsonPath("$.externalLink").value("https://meet.google.com/cnpm-progress-sync"))
			.andExpect(jsonPath("$.confirmedSlotId").value(confirmed.slotIds().get(0)))
			.andExpect(jsonPath("$.confirmedStartTime").value("2026-11-29T02:00:00Z"))
			.andExpect(jsonPath("$.confirmedEndTime").value("2026-11-29T03:30:00Z"))
			.andExpect(jsonPath("$.creator.id").value(this.memberBinh.getId()))
			.andExpect(jsonPath("$.creator.fullName").value("Trần Thái Bình"))
			.andExpect(jsonPath("$.isInvited").value(true))
			.andExpect(jsonPath("$.totalInvited").value(2))
			.andExpect(jsonPath("$.participants[*].id", contains(
					this.memberAn.getId().intValue(),
					this.leader.getId().intValue())))
			.andExpect(jsonPath("$.timeSlots", hasSize(2)));

		// LEADER không được mời vào cuộc họp do memberAn tạo vẫn xem được chi tiết với isInvited=false
		SeededMeeting memberCreated = insertVotingMeeting(this.groupAId, this.memberAn.getId(), "Họp nhóm nhỏ", null,
				null, FIXED_NOW, List.of(this.memberAn.getId()),
				List.of(slotRange(FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(7200))));
		this.mockMvc.perform(getMeetingDetail(this.groupAId, memberCreated.id(), this.leader))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.creator.id").value(this.memberAn.getId()))
			.andExpect(jsonPath("$.isInvited").value(false))
			.andExpect(jsonPath("$.totalInvited").value(1));
	}

	@Test
	void validatesQueryAndPathParametersAndEnforcesCheckOrder() throws Exception {
		SeededMeeting meeting = insertVotingMeeting(this.groupAId, this.leader.getId(), "Họp", null, null, FIXED_NOW,
				List.of(this.leader.getId()),
				List.of(slotRange(FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(7200))));

		// Tham số hợp lệ ở biên size=1, size=100
		this.mockMvc.perform(listMeetings(this.groupAId, this.memberAn).queryParam("size", "1"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.size").value(1));
		this.mockMvc.perform(listMeetings(this.groupAId, this.memberAn).queryParam("size", "100"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.size").value(100));

		// 400 BAD_REQUEST: status sai hoặc không phải chữ hoa, page/size/groupId/meetingId không phải số
		assertBadRequest(listMeetings(this.groupAId, this.memberAn).queryParam("status", "INVALID"));
		assertBadRequest(listMeetings(this.groupAId, this.memberAn).queryParam("status", "voting"));
		assertBadRequest(listMeetings(this.groupAId, this.memberAn).queryParam("status", "VOT ING"));
		assertBadRequest(listMeetings(this.groupAId, this.memberAn).queryParam("page", "abc"));
		assertBadRequest(listMeetings(this.groupAId, this.memberAn).queryParam("size", "1.5"));
		assertBadRequest(get("/api/groups/abc/meetings").header(AUTHORIZATION, bearerTokenOf(this.memberAn)));
		assertBadRequest(get("/api/groups/abc/meetings/{meetingId}", meeting.id())
			.header(AUTHORIZATION, bearerTokenOf(this.memberAn)));
		assertBadRequest(get("/api/groups/{groupId}/meetings/abc", this.groupAId)
			.header(AUTHORIZATION, bearerTokenOf(this.memberAn)));

		// Người ngoài nhóm gửi tham số sai -> ưu tiên 400 trước 404
		assertBadRequest(listMeetings(this.groupAId, this.outsider).queryParam("status", "INVALID"));
		assertBadRequest(get("/api/groups/{groupId}/meetings/abc", this.groupAId)
			.header(AUTHORIZATION, bearerTokenOf(this.outsider)));

		// 400 VALIDATION_ERROR: page < 0, size < 1, size > 100
		assertValidationError(listMeetings(this.groupAId, this.memberAn).queryParam("page", "-1"), "page");
		assertValidationError(listMeetings(this.groupAId, this.memberAn).queryParam("size", "0"), "size");
		assertValidationError(listMeetings(this.groupAId, this.memberAn).queryParam("size", "101"), "size");
		assertValidationError(listMeetings(this.groupAId, this.outsider).queryParam("page", "-1"), "page");

		this.mockMvc.perform(listMeetings(this.groupAId, this.memberAn).queryParam("page", "-1").queryParam("size", "0"))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors", hasSize(2)));

		// Chưa đăng nhập + tham số sai -> ưu tiên 401 UNAUTHORIZED trước 400
		assertProblemDetails(get("/api/groups/abc/meetings?status=INVALID&page=-1"), 401, "UNAUTHORIZED");
		assertProblemDetails(get("/api/groups/abc/meetings/xyz"), 401, "UNAUTHORIZED");
	}

	@Test
	void blocksUnauthenticatedUsersOutsidersRemovedMembersAndCrossGroupMeetings() throws Exception {
		SeededMeeting meetingA = insertVotingMeeting(this.groupAId, this.leader.getId(), "Họp nhóm A", null, null,
				FIXED_NOW, List.of(this.leader.getId()),
				List.of(slotRange(FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(7200))));
		SeededMeeting meetingB = insertVotingMeeting(this.groupBId, this.leaderB.getId(), "Họp nhóm B", null, null,
				FIXED_NOW, List.of(this.leaderB.getId()),
				List.of(slotRange(FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(7200))));

		// 401 UNAUTHORIZED: thiếu token, token sai, token hết hạn
		assertProblemDetails(get("/api/groups/{groupId}/meetings", this.groupAId), 401, "UNAUTHORIZED");
		assertProblemDetails(get("/api/groups/{groupId}/meetings/{meetingId}", this.groupAId, meetingA.id()),
				401, "UNAUTHORIZED");
		assertProblemDetails(get("/api/groups/{groupId}/meetings", this.groupAId)
			.header(AUTHORIZATION, "Bearer token-sai"), 401, "UNAUTHORIZED");

		Instant now = Instant.now();
		JwtClaimsSet expiredClaims = JwtClaimsSet.builder()
			.subject(this.memberAn.getId().toString())
			.issuedAt(now.minus(Duration.ofDays(2)))
			.expiresAt(now.minus(Duration.ofDays(1)))
			.build();
		String expiredToken = this.jwtEncoder
			.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), expiredClaims))
			.getTokenValue();
		assertProblemDetails(get("/api/groups/{groupId}/meetings/{meetingId}", this.groupAId, meetingA.id())
			.header(AUTHORIZATION, "Bearer " + expiredToken), 401, "UNAUTHORIZED");

		// 404 NOT_FOUND: người ngoài nhóm, thành viên nhóm khác, nhóm không tồn tại (không lộ tên nhóm hay tiêu đề)
		String outsiderListBody = this.mockMvc.perform(listMeetings(this.groupAId, this.outsider))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.errors").doesNotExist())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(outsiderListBody).doesNotContain("Nhóm A", "Họp nhóm A");
		String outsiderDetailBody = this.mockMvc.perform(getMeetingDetail(this.groupAId, meetingA.id(), this.outsider))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.errors").doesNotExist())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(outsiderDetailBody).doesNotContain("Nhóm A", "Họp nhóm A");
		assertProblemDetails(listMeetings(this.groupAId, this.leaderB), 404, "NOT_FOUND");
		assertProblemDetails(getMeetingDetail(this.groupAId, meetingA.id(), this.leaderB), 404, "NOT_FOUND");
		assertProblemDetails(listMeetings(this.groupBId + 9999L, this.leader), 404, "NOT_FOUND");

		// 404 NOT_FOUND: meetingId thuộc nhóm khác hoặc không tồn tại
		assertProblemDetails(getMeetingDetail(this.groupAId, meetingB.id(), this.leader), 404, "NOT_FOUND");
		assertProblemDetails(getMeetingDetail(this.groupAId, meetingB.id() + 9999L, this.leader), 404, "NOT_FOUND");

		// Thành viên vừa bị loại khỏi nhóm -> bị chặn 404 ngay ở request tiếp theo
		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.groupAId, this.memberAn.getId());
		assertProblemDetails(listMeetings(this.groupAId, this.memberAn), 404, "NOT_FOUND");
		assertProblemDetails(getMeetingDetail(this.groupAId, meetingA.id(), this.memberAn), 404, "NOT_FOUND");
	}

	private List<Long> collectAllPagesIds(long groupId, User caller, String statusFilter, int size,
			int expectedTotalItems, int expectedTotalPages) throws Exception {
		List<Long> allIds = new ArrayList<>();
		for (int page = 0; page < expectedTotalPages; page++) {
			String body = this.mockMvc.perform(listMeetings(groupId, caller)
					.queryParam("status", statusFilter)
					.queryParam("page", String.valueOf(page))
					.queryParam("size", String.valueOf(size)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.page").value(page))
				.andExpect(jsonPath("$.size").value(size))
				.andExpect(jsonPath("$.totalItems").value(expectedTotalItems))
				.andExpect(jsonPath("$.totalPages").value(expectedTotalPages))
				.andReturn()
				.getResponse()
				.getContentAsString();
			List<Number> pageIds = JsonPath.read(body, "$.items[*].id");
			pageIds.forEach((id) -> allIds.add(id.longValue()));
		}
		return allIds;
	}

	private void assertIdsForStatus(User caller, String statusFilter, long... expectedIds) throws Exception {
		MockHttpServletRequestBuilder request = listMeetings(this.groupAId, caller);
		if (statusFilter != null) {
			request.queryParam("status", statusFilter);
		}
		List<Integer> expectedList = new ArrayList<>(expectedIds.length);
		for (long expectedId : expectedIds) {
			expectedList.add((int) expectedId);
		}
		this.mockMvc.perform(request)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[*].id").value(expectedList))
			.andExpect(jsonPath("$.totalItems").value(expectedIds.length));
	}

	private long countPreparedStatements(ThrowingRunnable action) throws Exception {
		Statistics stats = this.entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		boolean wasEnabled = stats.isStatisticsEnabled();
		stats.setStatisticsEnabled(true);
		stats.clear();
		try {
			action.run();
			return stats.getPrepareStatementCount();
		}
		finally {
			stats.setStatisticsEnabled(wasEnabled);
		}
	}

	private SeededMeeting insertVotingMeeting(long groupId, long creatorId, String title, String description,
			String externalLink, Instant createdAt, List<Long> participantIds, List<SlotRange> slots) {
		Long meetingId = this.jdbcTemplate.queryForObject("""
				INSERT INTO meetings (group_id, creator_id, title, description, external_link, status,
					confirmed_slot_id, created_at, updated_at)
				VALUES (?, ?, ?, ?, ?, 'VOTING', NULL, ?, ?)
				RETURNING id""", Long.class, groupId, creatorId, title, description, externalLink,
				Timestamp.from(createdAt), Timestamp.from(createdAt));
		List<Long> slotIds = insertSlots(meetingId, slots);
		insertParticipants(meetingId, participantIds);
		return new SeededMeeting(meetingId, slotIds);
	}

	private SeededMeeting insertConfirmedMeeting(long groupId, long creatorId, String title, String description,
			String externalLink, Instant createdAt, List<Long> participantIds, SlotRange confirmedSlot,
			List<SlotRange> otherSlots) {
		Long meetingId = this.jdbcTemplate.queryForObject("""
				INSERT INTO meetings (group_id, creator_id, title, description, external_link, status,
					confirmed_slot_id, created_at, updated_at)
				VALUES (?, ?, ?, ?, ?, 'VOTING', NULL, ?, ?)
				RETURNING id""", Long.class, groupId, creatorId, title, description, externalLink,
				Timestamp.from(createdAt), Timestamp.from(createdAt));
		List<SlotRange> allSlots = new ArrayList<>(1 + otherSlots.size());
		allSlots.add(confirmedSlot);
		allSlots.addAll(otherSlots);
		List<Long> slotIds = insertSlots(meetingId, allSlots);
		Long confirmedSlotId = slotIds.get(0);
		this.jdbcTemplate.update("UPDATE meetings SET status = 'CONFIRMED', confirmed_slot_id = ? WHERE id = ?",
				confirmedSlotId, meetingId);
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

	private void assertBadRequest(MockHttpServletRequestBuilder request) throws Exception {
		assertProblemDetails(request, 400, "BAD_REQUEST");
	}

	private void assertValidationError(MockHttpServletRequestBuilder request, String expectedField) throws Exception {
		this.mockMvc.perform(request)
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.status").value(400))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value(expectedField))
			.andExpect(jsonPath("$.errors[0].message", not(blankOrNullString())));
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

	private MockHttpServletRequestBuilder listMeetings(long groupId, User caller) {
		return get("/api/groups/{groupId}/meetings", groupId).header(AUTHORIZATION, bearerTokenOf(caller));
	}

	private MockHttpServletRequestBuilder getMeetingDetail(long groupId, long meetingId, User caller) {
		return get("/api/groups/{groupId}/meetings/{meetingId}", groupId, meetingId)
			.header(AUTHORIZATION, bearerTokenOf(caller));
	}

	private String bearerTokenOf(User user) {
		return "Bearer " + this.jwtTokenService.issueAccessToken(user).getTokenValue();
	}

	private static SlotRange slotRange(Instant start, Instant end) {
		return new SlotRange(start, end);
	}

	private record SlotRange(Instant start, Instant end) {
	}

	private record SeededMeeting(Long id, List<Long> slotIds) {
	}

	@FunctionalInterface
	private interface ThrowingRunnable {

		void run() throws Exception;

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
