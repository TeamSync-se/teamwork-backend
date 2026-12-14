package com.teamwork.backend.dashboard;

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

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicReference;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.meeting.MeetingRepository;
import com.teamwork.backend.meeting.MeetingVoteRepository;
import com.teamwork.backend.task.TaskRepository;
import com.teamwork.backend.task.TaskStatus;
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
 * Kiểm thử tích hợp cho {@code GET /api/dashboard} (UC16, FR-23, FR-24, #32) với PostgreSQL 17 qua Testcontainers
 * và cấu hình Spring Security thật của ứng dụng.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, DashboardControllerTests.ClockConfig.class })
class DashboardControllerTests {

	private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

	private static final TimeZone TEST_TIME_ZONE = TimeZone.getTimeZone(VIETNAM_ZONE);

	/** 2026-11-10T10:00:00+07:00 (03:00:00Z) — cố định trong giờ hành chính Việt Nam. */
	private static final Instant FIXED_NOW = Instant.parse("2026-11-10T03:00:00Z");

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
	private MeetingVoteRepository voteRepository;

	@Autowired
	private MeetingRepository meetingRepository;

	@Autowired
	private TaskRepository taskRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private User caller;

	private User teammate;

	private User outsider;

	private WorkGroup groupA;

	private WorkGroup groupB;

	private WorkGroup groupC;

	@BeforeAll
	static void useVietnamTimeZone() {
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
		cleanDatabase();

		this.caller = this.userRepository
			.saveAndFlush(new User("Nguyễn Minh Tuấn", "tuan32@example.com", "$2a$10$hash1"));
		this.teammate = this.userRepository
			.saveAndFlush(new User("Phạm Đức An", "an32@example.com", "$2a$10$hash2"));
		this.outsider = this.userRepository
			.saveAndFlush(new User("Lê Thu Hà", "ha32@example.com", "$2a$10$hash3"));

		this.groupA = this.workGroupRepository
			.saveAndFlush(new WorkGroup("Đồ án Công nghệ phần mềm", "Nhóm A"));
		this.groupB = this.workGroupRepository
			.saveAndFlush(new WorkGroup("Phát triển ứng dụng Web", "Nhóm B"));
		this.groupC = this.workGroupRepository
			.saveAndFlush(new WorkGroup("Nhóm bí mật", "Nhóm ngoài phạm vi"));

		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupA, this.caller, GroupRole.LEADER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupA, this.teammate, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupB, this.caller, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupB, this.teammate, GroupRole.LEADER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupC, this.teammate, GroupRole.LEADER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupC, this.outsider, GroupRole.MEMBER));
	}

	@AfterEach
	void tearDown() {
		this.mutableClock.setInstant(FIXED_NOW);
		cleanDatabase();
	}

	private void cleanDatabase() {
		this.voteRepository.deleteAllInBatch();
		this.meetingRepository.deleteAllInBatch();
		this.taskRepository.deleteAllInBatch();
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	@Test
	void rejectsUnauthenticatedRequestsWith401() throws Exception {
		// Thiếu token (kể cả khi query sai kiểu, 401 vẫn ưu tiên trước 400)
		assertProblemDetails(get("/api/dashboard"), 401, "UNAUTHORIZED");
		assertProblemDetails(get("/api/dashboard?groupId=abc"), 401, "UNAUTHORIZED");

		// Token sai chữ ký / định dạng
		assertProblemDetails(get("/api/dashboard").header(AUTHORIZATION, "Bearer token-khong-hop-le"), 401,
				"UNAUTHORIZED");

		// Token đã hết hạn
		Instant now = Instant.now();
		JwtClaimsSet expiredClaims = JwtClaimsSet.builder()
			.subject(this.caller.getId().toString())
			.issuedAt(now.minus(Duration.ofDays(2)))
			.expiresAt(now.minus(Duration.ofDays(1)))
			.build();
		String expiredToken = this.jwtEncoder
			.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), expiredClaims))
			.getTokenValue();
		assertProblemDetails(get("/api/dashboard").header(AUTHORIZATION, "Bearer " + expiredToken), 401,
				"UNAUTHORIZED");
	}

	@Test
	void rejectsInvalidGroupIdQueryParameterWith400() throws Exception {
		assertProblemDetails(getDashboard(this.caller).queryParam("groupId", "abc"), 400, "BAD_REQUEST");
		assertProblemDetails(getDashboard(this.caller).queryParam("groupId", "1.5"), 400, "BAD_REQUEST");
		assertProblemDetails(
				post("/api/dashboard").header(AUTHORIZATION,
						"Bearer " + this.jwtTokenService.issueAccessToken(this.caller).getTokenValue()),
				405, "METHOD_NOT_ALLOWED");
	}

	@Test
	void returnsEmptyDashboardWhenUserHasNoGroups() throws Exception {
		User newcomer = this.userRepository
			.saveAndFlush(new User("Trần Mới Vào", "newcomer32@example.com", "$2a$10$hash4"));

		this.mockMvc.perform(getDashboard(newcomer))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.*", hasSize(5)))
			.andExpect(jsonPath("$.selectedGroupId").value(nullValue()))
			.andExpect(jsonPath("$.groups", empty()))
			.andExpect(jsonPath("$.assignedTasks", empty()))
			.andExpect(jsonPath("$.upcomingDeadlines", empty()))
			.andExpect(jsonPath("$.upcomingMeetings", empty()));
	}

	@Test
	void aggregatesTasksDeadlinesAndMeetingsAcrossJoinedGroups() throws Exception {
		LocalDate today = LocalDate.now(this.mutableClock); // 2026-11-10

		long overdueTaskId = insertTask(this.groupA.getId(), "Sửa lỗi quá hạn", "Mô tả chi tiết",
				today.minusDays(1), TaskStatus.IN_PROGRESS, this.caller.getId(), this.caller.getId(), FIXED_NOW);
		long dueTodayTaskId = insertTask(this.groupA.getId(), "Thiết kế giao diện đăng nhập", null,
				today, TaskStatus.TODO, this.caller.getId(), this.caller.getId(), FIXED_NOW);
		long duePlus1GroupBId = insertTask(this.groupB.getId(), "Viết API giỏ hàng", "Backend REST",
				today.plusDays(1), TaskStatus.IN_PROGRESS, this.caller.getId(), this.teammate.getId(), FIXED_NOW);
		long duePlus3GroupAId = insertTask(this.groupA.getId(), "Rà soát test case", null,
				today.plusDays(3), TaskStatus.TODO, this.caller.getId(), this.caller.getId(), FIXED_NOW);
		long duePlus5GroupBId = insertTask(this.groupB.getId(), "Tài liệu triển khai", "Ngoài ngưỡng 3 ngày",
				today.plusDays(5), TaskStatus.TODO, this.caller.getId(), this.teammate.getId(), FIXED_NOW);
		// Nhiệm vụ đã DONE, nhiệm vụ của người khác, nhiệm vụ nhóm C -> không được xuất hiện
		insertTask(this.groupA.getId(), "Nhiệm vụ đã xong", null, today, TaskStatus.DONE, this.caller.getId(),
				this.caller.getId(), FIXED_NOW);
		insertTask(this.groupA.getId(), "Nhiệm vụ của An", null, today, TaskStatus.TODO, this.teammate.getId(),
				this.caller.getId(), FIXED_NOW);
		insertTask(this.groupC.getId(), "Nhiệm vụ nhóm C", null, today, TaskStatus.TODO, this.outsider.getId(),
				this.teammate.getId(), FIXED_NOW);

		// Cuộc họp: CONFIRMED đang diễn ra ở nhóm A, CONFIRMED sắp tới ở nhóm B sớm hơn nhóm A
		long confirmedOngoingGroupAId = insertConfirmedMeeting(this.groupA.getId(), this.caller.getId(),
				"Họp đang diễn ra nhóm A", "https://meet.google.com/ongoing", FIXED_NOW.minusSeconds(7200),
				FIXED_NOW.minusSeconds(1800), FIXED_NOW.plusSeconds(1800),
				List.of(this.caller.getId(), this.teammate.getId()));
		long confirmedGroupBId = insertConfirmedMeeting(this.groupB.getId(), this.teammate.getId(),
				"Họp sprint nhóm B", null, FIXED_NOW.minusSeconds(3600),
				FIXED_NOW.plusSeconds(1800), FIXED_NOW.plusSeconds(5400),
				List.of(this.teammate.getId(), this.caller.getId()));
		long confirmedGroupAId = insertConfirmedMeeting(this.groupA.getId(), this.caller.getId(),
				"Họp kiểm tra tiến độ", "https://meet.google.com/cnpm-sync", FIXED_NOW.minusSeconds(7200),
				FIXED_NOW.plusSeconds(7200), FIXED_NOW.plusSeconds(10800),
				List.of(this.caller.getId(), this.teammate.getId()));

		// Cuộc họp VOTING: creator là caller (có vote), participant ở nhóm B (chưa vote), và creator không nằm trong participants
		SeededMeeting votingGroupA = insertVotingMeeting(this.groupA.getId(), this.caller.getId(),
				"Bình chọn giờ demo", null, FIXED_NOW.minusSeconds(1000),
				List.of(this.caller.getId(), this.teammate.getId()),
				List.of(slotRange(FIXED_NOW.plusSeconds(86400), FIXED_NOW.plusSeconds(90000))));
		insertVote(votingGroupA.slotIds().getFirst(), this.caller.getId(), FIXED_NOW);

		SeededMeeting votingGroupB = insertVotingMeeting(this.groupB.getId(), this.teammate.getId(),
				"Bình chọn retro tuần 2", "https://meet.google.com/retro", FIXED_NOW.minusSeconds(500),
				List.of(this.teammate.getId(), this.caller.getId()),
				List.of(slotRange(FIXED_NOW.plusSeconds(72000), FIXED_NOW.plusSeconds(75600))));

		SeededMeeting votingCreatorOnlyGroupA = insertVotingMeeting(this.groupA.getId(), this.caller.getId(),
				"Bình chọn do caller tạo nhưng không trong participants", null, FIXED_NOW.minusSeconds(200),
				List.of(this.teammate.getId()),
				List.of(slotRange(FIXED_NOW.plusSeconds(95000), FIXED_NOW.plusSeconds(98600))));

		// Cuộc họp phải bị loại: endTime == now, endTime < now, cùng nhóm nhưng không liên quan, nhóm C
		insertConfirmedMeeting(this.groupA.getId(), this.caller.getId(), "Họp vừa kết thúc đúng mốc now", null,
				FIXED_NOW.minusSeconds(7200), FIXED_NOW.minusSeconds(3600), FIXED_NOW,
				List.of(this.caller.getId()));
		insertConfirmedMeeting(this.groupA.getId(), this.caller.getId(), "Họp đã qua", null,
				FIXED_NOW.minusSeconds(10800), FIXED_NOW.minusSeconds(7200), FIXED_NOW.minusSeconds(3600),
				List.of(this.caller.getId()));
		insertConfirmedMeeting(this.groupA.getId(), this.teammate.getId(), "Họp nhóm A không mời caller", null,
				FIXED_NOW.minusSeconds(3600), FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(7200),
				List.of(this.teammate.getId()));
		insertConfirmedMeeting(this.groupC.getId(), this.teammate.getId(), "Họp nhóm C", null,
				FIXED_NOW.minusSeconds(3600), FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(7200),
				List.of(this.teammate.getId(), this.outsider.getId()));

		this.mockMvc.perform(getDashboard(this.caller))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.*", hasSize(5)))
			.andExpect(jsonPath("$.selectedGroupId").value(nullValue()))
			.andExpect(jsonPath("$.groups", hasSize(2)))
			.andExpect(jsonPath("$.groups[0].*", hasSize(3)))
			.andExpect(jsonPath("$.groups[0].id").value(this.groupB.getId()))
			.andExpect(jsonPath("$.groups[0].name").value("Phát triển ứng dụng Web"))
			.andExpect(jsonPath("$.groups[0].myRole").value("MEMBER"))
			.andExpect(jsonPath("$.groups[1].id").value(this.groupA.getId()))
			.andExpect(jsonPath("$.groups[1].myRole").value("LEADER"))
			.andExpect(jsonPath("$.assignedTasks", hasSize(5)))
			.andExpect(jsonPath("$.assignedTasks[*].id", contains(
					(int) overdueTaskId, (int) dueTodayTaskId, (int) duePlus1GroupBId, (int) duePlus3GroupAId,
					(int) duePlus5GroupBId)))
			.andExpect(jsonPath("$.assignedTasks[0].*", hasSize(8)))
			.andExpect(jsonPath("$.assignedTasks[0].groupId").value(this.groupA.getId()))
			.andExpect(jsonPath("$.assignedTasks[0].groupName").value("Đồ án Công nghệ phần mềm"))
			.andExpect(jsonPath("$.assignedTasks[0].description").value("Mô tả chi tiết"))
			.andExpect(jsonPath("$.assignedTasks[0].dueDate").value("2026-11-09"))
			.andExpect(jsonPath("$.assignedTasks[0].status").value("IN_PROGRESS"))
			.andExpect(jsonPath("$.assignedTasks[0].isOverdue").value(true))
			.andExpect(jsonPath("$.assignedTasks[1].description").value(nullValue()))
			.andExpect(jsonPath("$.assignedTasks[1].dueDate").value("2026-11-10"))
			.andExpect(jsonPath("$.assignedTasks[1].isOverdue").value(false))
			.andExpect(jsonPath("$.upcomingDeadlines", hasSize(4)))
			.andExpect(jsonPath("$.upcomingDeadlines[*].id", contains(
					(int) overdueTaskId, (int) dueTodayTaskId, (int) duePlus1GroupBId, (int) duePlus3GroupAId)))
			.andExpect(jsonPath("$.upcomingMeetings", hasSize(6)))
			.andExpect(jsonPath("$.upcomingMeetings[*].id", contains(
					(int) confirmedOngoingGroupAId, (int) confirmedGroupBId, (int) confirmedGroupAId,
					votingGroupB.id().intValue(), votingGroupA.id().intValue(),
					votingCreatorOnlyGroupA.id().intValue())))
			.andExpect(jsonPath("$.upcomingMeetings[0].*", hasSize(10)))
			.andExpect(jsonPath("$.upcomingMeetings[0].groupId").value(this.groupA.getId()))
			.andExpect(jsonPath("$.upcomingMeetings[0].confirmedStartTime").value("2026-11-10T02:30:00Z"))
			.andExpect(jsonPath("$.upcomingMeetings[0].confirmedEndTime").value("2026-11-10T03:30:00Z"))
			.andExpect(jsonPath("$.upcomingMeetings[0].externalLink").value("https://meet.google.com/ongoing"))
			.andExpect(jsonPath("$.upcomingMeetings[1].groupId").value(this.groupB.getId()))
			.andExpect(jsonPath("$.upcomingMeetings[1].groupName").value("Phát triển ứng dụng Web"))
			.andExpect(jsonPath("$.upcomingMeetings[1].status").value("CONFIRMED"))
			.andExpect(jsonPath("$.upcomingMeetings[1].externalLink").value(nullValue()))
			.andExpect(jsonPath("$.upcomingMeetings[1].confirmedStartTime", matchesPattern(ISO_UTC_SECONDS)))
			.andExpect(jsonPath("$.upcomingMeetings[1].confirmedEndTime", matchesPattern(ISO_UTC_SECONDS)))
			.andExpect(jsonPath("$.upcomingMeetings[1].hasMyVote").value(false))
			.andExpect(jsonPath("$.upcomingMeetings[1].createdAt", matchesPattern(ISO_UTC_SECONDS)))
			.andExpect(jsonPath("$.upcomingMeetings[2].externalLink").value("https://meet.google.com/cnpm-sync"))
			.andExpect(jsonPath("$.upcomingMeetings[3].status").value("VOTING"))
			.andExpect(jsonPath("$.upcomingMeetings[3].confirmedStartTime").value(nullValue()))
			.andExpect(jsonPath("$.upcomingMeetings[3].confirmedEndTime").value(nullValue()))
			.andExpect(jsonPath("$.upcomingMeetings[3].hasMyVote").value(false))
			.andExpect(jsonPath("$.upcomingMeetings[4].hasMyVote").value(true))
			.andExpect(jsonPath("$.upcomingMeetings[5].status").value("VOTING"))
			.andExpect(jsonPath("$.upcomingMeetings[5].hasMyVote").value(false));
	}

	@Test
	void filtersByGroupAndSupportsEmptyGroupIdParam() throws Exception {
		LocalDate today = LocalDate.now(this.mutableClock);
		long taskGroupAId = insertTask(this.groupA.getId(), "Nhiệm vụ nhóm A", null, today,
				TaskStatus.TODO, this.caller.getId(), this.caller.getId(), FIXED_NOW);
		long taskGroupBId = insertTask(this.groupB.getId(), "Nhiệm vụ nhóm B", null, today.plusDays(1),
				TaskStatus.IN_PROGRESS, this.caller.getId(), this.teammate.getId(), FIXED_NOW);

		long meetingGroupAId = insertConfirmedMeeting(this.groupA.getId(), this.caller.getId(),
				"Họp nhóm A", null, FIXED_NOW.minusSeconds(1000),
				FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(7200),
				List.of(this.caller.getId()));
		long meetingGroupBId = insertConfirmedMeeting(this.groupB.getId(), this.teammate.getId(),
				"Họp nhóm B", null, FIXED_NOW.minusSeconds(1000),
				FIXED_NOW.plusSeconds(1800), FIXED_NOW.plusSeconds(5400),
				List.of(this.caller.getId(), this.teammate.getId()));

		// Lọc theo nhóm A: vẫn giữ đủ 2 nhóm trong dropdown `groups`, nhưng chỉ trả dữ liệu nhóm A
		this.mockMvc.perform(getDashboard(this.caller).queryParam("groupId", this.groupA.getId().toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.selectedGroupId").value(this.groupA.getId()))
			.andExpect(jsonPath("$.groups", hasSize(2)))
			.andExpect(jsonPath("$.assignedTasks[*].id", contains((int) taskGroupAId)))
			.andExpect(jsonPath("$.upcomingDeadlines[*].id", contains((int) taskGroupAId)))
			.andExpect(jsonPath("$.upcomingMeetings[*].id", contains((int) meetingGroupAId)));

		// Truyền groupId rỗng -> quay về chế độ tổng hợp
		this.mockMvc.perform(getDashboard(this.caller).queryParam("groupId", ""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.selectedGroupId").value(nullValue()))
			.andExpect(jsonPath("$.assignedTasks[*].id", contains((int) taskGroupAId, (int) taskGroupBId)))
			.andExpect(jsonPath("$.upcomingMeetings[*].id", contains((int) meetingGroupBId, (int) meetingGroupAId)));
	}

	@Test
	void evaluatesOverdueAndDueSoonBoundariesUsingVietnamTimezone() throws Exception {
		// 00:30 giờ Việt Nam ngày 2026-11-30 (UTC vẫn đang là 2026-11-29T17:30:00Z)
		Instant vnMidnightPassed = Instant.parse("2026-11-29T17:30:00Z");
		this.mutableClock.setInstant(vnMidnightPassed);

		long overdueId = insertTask(this.groupA.getId(), "Hạn 29/11", null, LocalDate.of(2026, 11, 29),
				TaskStatus.TODO, this.caller.getId(), this.caller.getId(), vnMidnightPassed);
		long dueTodayId = insertTask(this.groupA.getId(), "Hạn 30/11", null, LocalDate.of(2026, 11, 30),
				TaskStatus.IN_PROGRESS, this.caller.getId(), this.caller.getId(), vnMidnightPassed);
		long duePlus3Id = insertTask(this.groupA.getId(), "Hạn 03/12", null, LocalDate.of(2026, 12, 3),
				TaskStatus.TODO, this.caller.getId(), this.caller.getId(), vnMidnightPassed);
		long duePlus4Id = insertTask(this.groupA.getId(), "Hạn 04/12", null, LocalDate.of(2026, 12, 4),
				TaskStatus.TODO, this.caller.getId(), this.caller.getId(), vnMidnightPassed);

		this.mockMvc.perform(getDashboard(this.caller))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.assignedTasks[*].id", contains(
					(int) overdueId, (int) dueTodayId, (int) duePlus3Id, (int) duePlus4Id)))
			.andExpect(jsonPath("$.assignedTasks[*].isOverdue", contains(true, false, false, false)))
			.andExpect(jsonPath("$.upcomingDeadlines[*].id", contains(
					(int) overdueId, (int) dueTodayId, (int) duePlus3Id)));
	}

	@Test
	void blocksNonMembersWith404WithoutLeakingGroupExistence() throws Exception {
		String outsiderBody = this.mockMvc
			.perform(getDashboard(this.outsider).queryParam("groupId", this.groupA.getId().toString()))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"))
			.andExpect(jsonPath("$.errors").doesNotExist())
			.andReturn()
			.getResponse()
			.getContentAsString();

		String otherGroupMemberBody = this.mockMvc
			.perform(getDashboard(this.caller).queryParam("groupId", this.groupC.getId().toString()))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"))
			.andExpect(jsonPath("$.errors").doesNotExist())
			.andReturn()
			.getResponse()
			.getContentAsString();

		String missingGroupBody = this.mockMvc
			.perform(getDashboard(this.caller).queryParam("groupId", "999999"))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"))
			.andExpect(jsonPath("$.errors").doesNotExist())
			.andReturn()
			.getResponse()
			.getContentAsString();

		assertThat(outsiderBody)
			.contains("\"detail\":\"Không tìm thấy nhóm\"")
			.doesNotContain("Đồ án Công nghệ phần mềm");
		assertThat(otherGroupMemberBody)
			.contains("\"detail\":\"Không tìm thấy nhóm\"")
			.doesNotContain("Nhóm bí mật");
		assertThat(missingGroupBody).contains("\"detail\":\"Không tìm thấy nhóm\"");

		assertProblemDetails(getDashboard(this.caller).queryParam("groupId", "0"), 404, "NOT_FOUND");
		assertProblemDetails(getDashboard(this.caller).queryParam("groupId", "-1"), 404, "NOT_FOUND");
	}

	@Test
	void revokesAccessImmediatelyWhenUserRemovedFromGroup() throws Exception {
		LocalDate today = LocalDate.now(this.mutableClock);
		insertTask(this.groupA.getId(), "Nhiệm vụ nhóm A", null, today,
				TaskStatus.IN_PROGRESS, this.caller.getId(), this.caller.getId(), FIXED_NOW);
		long taskGroupBId = insertTask(this.groupB.getId(), "Nhiệm vụ nhóm B", null, today.plusDays(1),
				TaskStatus.TODO, this.caller.getId(), this.teammate.getId(), FIXED_NOW);

		insertConfirmedMeeting(this.groupA.getId(), this.caller.getId(), "Họp nhóm A", null,
				FIXED_NOW.minusSeconds(1000), FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(7200),
				List.of(this.caller.getId()));
		insertVotingMeeting(this.groupA.getId(), this.caller.getId(), "Bình chọn nhóm A", null,
				FIXED_NOW.minusSeconds(500), List.of(this.teammate.getId()),
				List.of(slotRange(FIXED_NOW.plusSeconds(10800), FIXED_NOW.plusSeconds(14400))));
		long meetingGroupBId = insertConfirmedMeeting(this.groupB.getId(), this.teammate.getId(), "Họp nhóm B", null,
				FIXED_NOW.minusSeconds(1000), FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(7200),
				List.of(this.caller.getId(), this.teammate.getId()));

		// Mô phỏng thu hồi quyền thành viên ở #14 (giữ nguyên dữ liệu lịch sử trong tasks/meetings/participants)
		int deleted = this.jdbcTemplate.update(
				"DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.groupA.getId(), this.caller.getId());
		assertThat(deleted).isEqualTo(1);

		// Chế độ tổng hợp lập tức không còn dữ liệu của nhóm A
		this.mockMvc.perform(getDashboard(this.caller))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.groups", hasSize(1)))
			.andExpect(jsonPath("$.groups[0].id").value(this.groupB.getId()))
			.andExpect(jsonPath("$.assignedTasks[*].id", contains((int) taskGroupBId)))
			.andExpect(jsonPath("$.upcomingDeadlines[*].id", contains((int) taskGroupBId)))
			.andExpect(jsonPath("$.upcomingMeetings[*].id", contains((int) meetingGroupBId)));

		// Lọc theo nhóm A bị chặn 404 ngay ở request kế tiếp
		assertProblemDetails(getDashboard(this.caller).queryParam("groupId", this.groupA.getId().toString()),
				404, "NOT_FOUND");
	}

	@Test
	void avoidsNPlusOneQueriesWhenScalingGroupsTasksAndMeetings() throws Exception {
		LocalDate today = LocalDate.now(this.mutableClock);
		insertTask(this.groupA.getId(), "Nhiệm vụ nhỏ 1", null, today, TaskStatus.TODO,
				this.caller.getId(), this.caller.getId(), FIXED_NOW);
		insertConfirmedMeeting(this.groupA.getId(), this.caller.getId(), "Họp nhỏ 1", null,
				FIXED_NOW.minusSeconds(1000), FIXED_NOW.plusSeconds(3600), FIXED_NOW.plusSeconds(7200),
				List.of(this.caller.getId()));

		long smallAggregateStatements = countPreparedStatements(
				() -> this.mockMvc.perform(getDashboard(this.caller)).andExpect(status().isOk()));
		long smallFilteredStatements = countPreparedStatements(
				() -> this.mockMvc.perform(getDashboard(this.caller)
					.queryParam("groupId", this.groupA.getId().toString()))
					.andExpect(status().isOk()));

		// Thêm nhóm thứ 3 cùng nhiều nhiệm vụ và cuộc họp
		WorkGroup groupD = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm D", "Mở rộng"));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupD, this.caller, GroupRole.MEMBER));
		List<WorkGroup> userGroups = List.of(this.groupA, this.groupB, groupD);
		for (int i = 0; i < 9; i++) {
			WorkGroup targetGroup = userGroups.get(i % userGroups.size());
			insertTask(targetGroup.getId(), "Nhiệm vụ mở rộng " + i, "Mô tả " + i, today.plusDays(i % 5),
					TaskStatus.IN_PROGRESS, this.caller.getId(), this.caller.getId(), FIXED_NOW);
			SeededMeeting meeting = insertVotingMeeting(targetGroup.getId(), this.caller.getId(),
					"Họp mở rộng " + i, null, FIXED_NOW.minusSeconds(500 + i),
					List.of(this.caller.getId()),
					List.of(slotRange(FIXED_NOW.plusSeconds(3600L * (i + 1)), FIXED_NOW.plusSeconds(3600L * (i + 2)))));
			if (i % 2 == 0) {
				insertVote(meeting.slotIds().getFirst(), this.caller.getId(), FIXED_NOW);
			}
		}

		long largeAggregateStatements = countPreparedStatements(
				() -> this.mockMvc.perform(getDashboard(this.caller)).andExpect(status().isOk()));
		long largeFilteredStatements = countPreparedStatements(
				() -> this.mockMvc.perform(getDashboard(this.caller)
					.queryParam("groupId", this.groupA.getId().toString()))
					.andExpect(status().isOk()));

		assertThat(smallAggregateStatements).isLessThanOrEqualTo(4L);
		assertThat(largeAggregateStatements).isEqualTo(smallAggregateStatements);
		assertThat(smallFilteredStatements).isLessThanOrEqualTo(5L);
		assertThat(largeFilteredStatements).isEqualTo(smallFilteredStatements);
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

	private long insertTask(long groupId, String title, String description, LocalDate dueDate, TaskStatus status,
			long assigneeId, long creatorId, Instant timestamp) {
		Timestamp ts = Timestamp.from(timestamp);
		Long id = this.jdbcTemplate.queryForObject("""
				INSERT INTO tasks (group_id, title, description, due_date, status, assignee_id, creator_id, created_at, updated_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
				RETURNING id""",
				Long.class, groupId, title, description, Date.valueOf(dueDate), status.name(), assigneeId, creatorId, ts,
				ts);
		assertThat(id).isNotNull();
		return id;
	}

	private long insertConfirmedMeeting(long groupId, long creatorId, String title, String externalLink,
			Instant createdAt, Instant startTime, Instant endTime, List<Long> participantIds) {
		Timestamp createdTs = Timestamp.from(createdAt);
		Long meetingId = this.jdbcTemplate.queryForObject("""
				INSERT INTO meetings (group_id, creator_id, title, description, external_link, status,
					confirmed_slot_id, created_at, updated_at)
				VALUES (?, ?, ?, NULL, ?, 'VOTING', NULL, ?, ?)
				RETURNING id""",
				Long.class, groupId, creatorId, title, externalLink, createdTs, createdTs);
		assertThat(meetingId).isNotNull();
		Long slotId = this.jdbcTemplate.queryForObject("""
				INSERT INTO meeting_time_slots (meeting_id, start_time, end_time)
				VALUES (?, ?, ?)
				RETURNING id""",
				Long.class, meetingId, Timestamp.from(startTime), Timestamp.from(endTime));
		assertThat(slotId).isNotNull();
		for (Long userId : participantIds) {
			this.jdbcTemplate.update("INSERT INTO meeting_participants (meeting_id, user_id) VALUES (?, ?)",
					meetingId, userId);
		}
		this.jdbcTemplate.update("UPDATE meetings SET status = 'CONFIRMED', confirmed_slot_id = ? WHERE id = ?",
				slotId, meetingId);
		return meetingId;
	}

	private SeededMeeting insertVotingMeeting(long groupId, long creatorId, String title, String externalLink,
			Instant createdAt, List<Long> participantIds, List<SlotRange> slots) {
		Timestamp createdTs = Timestamp.from(createdAt);
		Long meetingId = this.jdbcTemplate.queryForObject("""
				INSERT INTO meetings (group_id, creator_id, title, description, external_link, status,
					confirmed_slot_id, created_at, updated_at)
				VALUES (?, ?, ?, NULL, ?, 'VOTING', NULL, ?, ?)
				RETURNING id""",
				Long.class, groupId, creatorId, title, externalLink, createdTs, createdTs);
		assertThat(meetingId).isNotNull();
		List<Long> slotIds = new ArrayList<>(slots.size());
		for (SlotRange slot : slots) {
			Long slotId = this.jdbcTemplate.queryForObject("""
					INSERT INTO meeting_time_slots (meeting_id, start_time, end_time)
					VALUES (?, ?, ?)
					RETURNING id""",
					Long.class, meetingId, Timestamp.from(slot.start()), Timestamp.from(slot.end()));
			assertThat(slotId).isNotNull();
			slotIds.add(slotId);
		}
		for (Long userId : participantIds) {
			this.jdbcTemplate.update("INSERT INTO meeting_participants (meeting_id, user_id) VALUES (?, ?)",
					meetingId, userId);
		}
		return new SeededMeeting(meetingId, slotIds);
	}

	private void insertVote(long slotId, long userId, Instant createdAt) {
		this.jdbcTemplate.update(
				"INSERT INTO meeting_votes (slot_id, user_id, created_at) VALUES (?, ?, ?)",
				slotId, userId, Timestamp.from(createdAt));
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

	private MockHttpServletRequestBuilder getDashboard(User user) {
		return get("/api/dashboard").header(AUTHORIZATION, "Bearer " + this.jwtTokenService.issueAccessToken(user).getTokenValue());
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
			return new MutableClock(FIXED_NOW, VIETNAM_ZONE);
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
