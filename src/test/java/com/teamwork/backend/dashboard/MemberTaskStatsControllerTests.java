package com.teamwork.backend.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.blankOrNullString;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.task.TaskRepository;
import com.teamwork.backend.task.TaskStatus;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Kiểm thử tích hợp cho {@code GET /api/groups/{groupId}/member-task-stats} (#41) với PostgreSQL 17 qua
 * Testcontainers và bean {@link Clock} đặt múi giờ {@link ZoneOffset#UTC} để bảo đảm ranh giới ngày luôn được suy
 * ra theo múi giờ {@code Asia/Ho_Chi_Minh}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, MemberTaskStatsControllerTests.ClockConfig.class })
class MemberTaskStatsControllerTests {

	/** 2026-11-10T03:00:00Z = 2026-11-10T10:00:00+07:00. */
	private static final Instant FIXED_NOW = Instant.parse("2026-11-10T03:00:00Z");

	private static final LocalDate FIXED_VN_TODAY = LocalDate.of(2026, 11, 10);

	private static final String STATS_PATH = "/api/groups/{groupId}/member-task-stats";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private MutableClock mutableClock;

	@Autowired
	private JwtTokenService jwtTokenService;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Autowired
	private JsonMapper jsonMapper;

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

	private User leader;

	private User memberA;

	private User memberB;

	private User outsider;

	private WorkGroup groupA;

	private WorkGroup groupB;

	@BeforeEach
	void setUp() {
		this.mutableClock.setInstant(FIXED_NOW);
		cleanDatabase();

		this.leader = saveUser("Nguyễn Minh Tuấn", "leader41@example.com");
		this.memberA = saveUser("Phạm Đức An", "membera41@example.com");
		this.memberB = saveUser("Lê Thu Hà", "memberb41@example.com");
		this.outsider = saveUser("Trần Ngoài Nhóm", "outsider41@example.com");

		this.groupA = this.workGroupRepository.saveAndFlush(new WorkGroup("Đồ án CNPM", "Nhóm A"));
		this.groupB = this.workGroupRepository.saveAndFlush(new WorkGroup("Phát triển Web", "Nhóm B"));

		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupA, this.leader, GroupRole.LEADER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupA, this.memberA, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupA, this.memberB, GroupRole.MEMBER));

		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupB, this.memberA, GroupRole.LEADER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(this.groupB, this.leader, GroupRole.MEMBER));
	}

	@AfterEach
	void tearDown() {
		this.mutableClock.setInstant(FIXED_NOW);
		cleanDatabase();
	}

	private void cleanDatabase() {
		this.jdbcTemplate.update("DELETE FROM notifications");
		this.taskRepository.deleteAllInBatch();
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	@Test
	void allowsLeaderAndMemberAndComputesAllFiveCountersAccurately() throws Exception {
		// leader: 1 TODO quá hạn, 1 IN_PROGRESS đúng hôm nay, 1 DONE quá hạn (không trễ), 1 TODO tương lai
		insertTask(this.groupA.getId(), "TODO quá hạn", FIXED_VN_TODAY.minusDays(1), TaskStatus.TODO,
				this.leader.getId(), this.leader.getId(), FIXED_NOW);
		insertTask(this.groupA.getId(), "IN_PROGRESS hôm nay", FIXED_VN_TODAY, TaskStatus.IN_PROGRESS,
				this.leader.getId(), this.leader.getId(), FIXED_NOW);
		insertTask(this.groupA.getId(), "DONE quá hạn", FIXED_VN_TODAY.minusDays(2), TaskStatus.DONE,
				this.leader.getId(), this.leader.getId(), FIXED_NOW);
		insertTask(this.groupA.getId(), "TODO tương lai", FIXED_VN_TODAY.plusDays(3), TaskStatus.TODO,
				this.leader.getId(), this.leader.getId(), FIXED_NOW);

		// memberA: 1 IN_PROGRESS quá hạn, 1 DONE tương lai
		insertTask(this.groupA.getId(), "IN_PROGRESS quá hạn", FIXED_VN_TODAY.minusDays(3), TaskStatus.IN_PROGRESS,
				this.memberA.getId(), this.leader.getId(), FIXED_NOW);
		insertTask(this.groupA.getId(), "DONE tương lai", FIXED_VN_TODAY.plusDays(1), TaskStatus.DONE,
				this.memberA.getId(), this.leader.getId(), FIXED_NOW);

		// memberB: chưa có nhiệm vụ

		String leaderBody = this.mockMvc.perform(getStats(this.leader, this.groupA.getId()))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.*", hasSize(3)))
			.andExpect(jsonPath("$.groupId").value(this.groupA.getId()))
			.andExpect(jsonPath("$.summary.*", hasSize(5)))
			.andExpect(jsonPath("$.summary.totalTasks").value(6))
			.andExpect(jsonPath("$.summary.todoCount").value(2))
			.andExpect(jsonPath("$.summary.inProgressCount").value(2))
			.andExpect(jsonPath("$.summary.doneCount").value(2))
			.andExpect(jsonPath("$.summary.overdueCount").value(2))
			.andExpect(jsonPath("$.members", hasSize(3)))
			.andExpect(jsonPath("$.members[0].*", hasSize(8)))
			.andExpect(jsonPath("$.members[0].userId").value(this.leader.getId()))
			.andExpect(jsonPath("$.members[0].fullName").value("Nguyễn Minh Tuấn"))
			.andExpect(jsonPath("$.members[0].role").value("LEADER"))
			.andExpect(jsonPath("$.members[0].totalTasks").value(4))
			.andExpect(jsonPath("$.members[0].todoCount").value(2))
			.andExpect(jsonPath("$.members[0].inProgressCount").value(1))
			.andExpect(jsonPath("$.members[0].doneCount").value(1))
			.andExpect(jsonPath("$.members[0].overdueCount").value(1))
			.andExpect(jsonPath("$.members[1].*", hasSize(8)))
			.andExpect(jsonPath("$.members[1].userId").value(this.memberA.getId()))
			.andExpect(jsonPath("$.members[1].fullName").value("Phạm Đức An"))
			.andExpect(jsonPath("$.members[1].role").value("MEMBER"))
			.andExpect(jsonPath("$.members[1].totalTasks").value(2))
			.andExpect(jsonPath("$.members[1].todoCount").value(0))
			.andExpect(jsonPath("$.members[1].inProgressCount").value(1))
			.andExpect(jsonPath("$.members[1].doneCount").value(1))
			.andExpect(jsonPath("$.members[1].overdueCount").value(1))
			.andExpect(jsonPath("$.members[2].*", hasSize(8)))
			.andExpect(jsonPath("$.members[2].userId").value(this.memberB.getId()))
			.andExpect(jsonPath("$.members[2].fullName").value("Lê Thu Hà"))
			.andExpect(jsonPath("$.members[2].role").value("MEMBER"))
			.andExpect(jsonPath("$.members[2].totalTasks").value(0))
			.andExpect(jsonPath("$.members[2].todoCount").value(0))
			.andExpect(jsonPath("$.members[2].inProgressCount").value(0))
			.andExpect(jsonPath("$.members[2].doneCount").value(0))
			.andExpect(jsonPath("$.members[2].overdueCount").value(0))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		String memberBody = this.mockMvc.perform(getStats(this.memberA, this.groupA.getId()))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		assertThat(this.jsonMapper.readTree(memberBody)).isEqualTo(this.jsonMapper.readTree(leaderBody));
	}

	@Test
	void reflectsOverdueTaskStatusTransitionsThroughTaskStatusEndpoint() throws Exception {
		long overdueTaskId = insertTask(this.groupA.getId(), "Báo cáo tuần quá hạn",
				FIXED_VN_TODAY.minusDays(1), TaskStatus.IN_PROGRESS,
				this.memberA.getId(), this.leader.getId(), FIXED_NOW);

		// Ban đầu: inProgressCount = 1, doneCount = 0, overdueCount = 1
		this.mockMvc.perform(getStats(this.leader, this.groupA.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.totalTasks").value(1))
			.andExpect(jsonPath("$.summary.inProgressCount").value(1))
			.andExpect(jsonPath("$.summary.doneCount").value(0))
			.andExpect(jsonPath("$.summary.overdueCount").value(1))
			.andExpect(jsonPath("$.members[1].inProgressCount").value(1))
			.andExpect(jsonPath("$.members[1].doneCount").value(0))
			.andExpect(jsonPath("$.members[1].overdueCount").value(1));

		// Người phụ trách chuyển sang DONE qua API #22 -> hết trễ hạn
		this.mockMvc.perform(patch("/api/groups/{groupId}/tasks/{taskId}/status", this.groupA.getId(), overdueTaskId)
				.header(AUTHORIZATION, bearer(this.memberA))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"status\":\"DONE\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("DONE"));

		this.mockMvc.perform(getStats(this.leader, this.groupA.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.totalTasks").value(1))
			.andExpect(jsonPath("$.summary.inProgressCount").value(0))
			.andExpect(jsonPath("$.summary.doneCount").value(1))
			.andExpect(jsonPath("$.summary.overdueCount").value(0))
			.andExpect(jsonPath("$.members[1].inProgressCount").value(0))
			.andExpect(jsonPath("$.members[1].doneCount").value(1))
			.andExpect(jsonPath("$.members[1].overdueCount").value(0));

		// Chuyển ngược về IN_PROGRESS qua API #22 -> tính trễ hạn trở lại
		this.mockMvc.perform(patch("/api/groups/{groupId}/tasks/{taskId}/status", this.groupA.getId(), overdueTaskId)
				.header(AUTHORIZATION, bearer(this.leader))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"status\":\"IN_PROGRESS\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("IN_PROGRESS"));

		this.mockMvc.perform(getStats(this.memberA, this.groupA.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.totalTasks").value(1))
			.andExpect(jsonPath("$.summary.todoCount").value(0))
			.andExpect(jsonPath("$.summary.inProgressCount").value(1))
			.andExpect(jsonPath("$.summary.doneCount").value(0))
			.andExpect(jsonPath("$.summary.overdueCount").value(1))
			.andExpect(jsonPath("$.members[1].todoCount").value(0))
			.andExpect(jsonPath("$.members[1].inProgressCount").value(1))
			.andExpect(jsonPath("$.members[1].doneCount").value(0))
			.andExpect(jsonPath("$.members[1].overdueCount").value(1));

		// Chuyển tiếp sang TODO qua API #22 -> vẫn tính trễ hạn và dịch chuyển từ inProgressCount sang todoCount
		this.mockMvc.perform(patch("/api/groups/{groupId}/tasks/{taskId}/status", this.groupA.getId(), overdueTaskId)
				.header(AUTHORIZATION, bearer(this.memberA))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"status\":\"TODO\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("TODO"));

		this.mockMvc.perform(getStats(this.leader, this.groupA.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.totalTasks").value(1))
			.andExpect(jsonPath("$.summary.todoCount").value(1))
			.andExpect(jsonPath("$.summary.inProgressCount").value(0))
			.andExpect(jsonPath("$.summary.doneCount").value(0))
			.andExpect(jsonPath("$.summary.overdueCount").value(1))
			.andExpect(jsonPath("$.members[1].todoCount").value(1))
			.andExpect(jsonPath("$.members[1].inProgressCount").value(0))
			.andExpect(jsonPath("$.members[1].doneCount").value(0))
			.andExpect(jsonPath("$.members[1].overdueCount").value(1));
	}

	@Test
	void handlesMemberWithoutTasksAndGroupWithoutTasks() throws Exception {
		// Nhóm A chưa có nhiệm vụ nào: summary toàn 0, members vẫn đủ 3 thành viên với cả 5 bộ đếm bằng 0
		this.mockMvc.perform(getStats(this.leader, this.groupA.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.groupId").value(this.groupA.getId()))
			.andExpect(jsonPath("$.summary.totalTasks").value(0))
			.andExpect(jsonPath("$.summary.todoCount").value(0))
			.andExpect(jsonPath("$.summary.inProgressCount").value(0))
			.andExpect(jsonPath("$.summary.doneCount").value(0))
			.andExpect(jsonPath("$.summary.overdueCount").value(0))
			.andExpect(jsonPath("$.members", hasSize(3)))
			.andExpect(jsonPath("$.members[*].userId", contains(
					this.leader.getId().intValue(),
					this.memberA.getId().intValue(),
					this.memberB.getId().intValue())))
			.andExpect(jsonPath("$.members[*].totalTasks", contains(0, 0, 0)))
			.andExpect(jsonPath("$.members[*].overdueCount", contains(0, 0, 0)));

		// Chỉ giao việc cho leader; memberA và memberB vẫn xuất hiện với cả 5 bộ đếm bằng 0
		insertTask(this.groupA.getId(), "Việc duy nhất", FIXED_VN_TODAY, TaskStatus.TODO,
				this.leader.getId(), this.leader.getId(), FIXED_NOW);

		this.mockMvc.perform(getStats(this.memberB, this.groupA.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.totalTasks").value(1))
			.andExpect(jsonPath("$.summary.todoCount").value(1))
			.andExpect(jsonPath("$.members[1].userId").value(this.memberA.getId()))
			.andExpect(jsonPath("$.members[1].totalTasks").value(0))
			.andExpect(jsonPath("$.members[1].todoCount").value(0))
			.andExpect(jsonPath("$.members[1].inProgressCount").value(0))
			.andExpect(jsonPath("$.members[1].doneCount").value(0))
			.andExpect(jsonPath("$.members[1].overdueCount").value(0))
			.andExpect(jsonPath("$.members[2].userId").value(this.memberB.getId()))
			.andExpect(jsonPath("$.members[2].totalTasks").value(0));
	}

	@Test
	void evaluatesOverdueBoundaryAtUtcVietnamDateCrossoverWithUtcClock() throws Exception {
		// Clock đang đặt zone UTC. 18:30Z ngày 2026-11-29 = 01:30+07:00 ngày 2026-11-30
		Instant vnAfterMidnight = Instant.parse("2026-11-29T18:30:00Z");
		this.mutableClock.setInstant(vnAfterMidnight);

		insertTask(this.groupA.getId(), "TODO hạn 29/11", LocalDate.of(2026, 11, 29), TaskStatus.TODO,
				this.leader.getId(), this.leader.getId(), vnAfterMidnight);
		insertTask(this.groupA.getId(), "IN_PROGRESS hạn 29/11", LocalDate.of(2026, 11, 29), TaskStatus.IN_PROGRESS,
				this.memberA.getId(), this.leader.getId(), vnAfterMidnight);
		insertTask(this.groupA.getId(), "DONE hạn 29/11", LocalDate.of(2026, 11, 29), TaskStatus.DONE,
				this.memberB.getId(), this.leader.getId(), vnAfterMidnight);
		insertTask(this.groupA.getId(), "TODO hạn 30/11", LocalDate.of(2026, 11, 30), TaskStatus.TODO,
				this.leader.getId(), this.leader.getId(), vnAfterMidnight);

		this.mockMvc.perform(getStats(this.leader, this.groupA.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.totalTasks").value(4))
			.andExpect(jsonPath("$.summary.overdueCount").value(2))
			.andExpect(jsonPath("$.members[0].overdueCount").value(1))
			.andExpect(jsonPath("$.members[1].overdueCount").value(1))
			.andExpect(jsonPath("$.members[2].overdueCount").value(0));

		// Đúng mốc giao ngày Việt Nam: 17:00:00Z ngày 2026-11-29 = 00:00:00+07:00 ngày 2026-11-30 -> vẫn tính trễ hạn
		this.mutableClock.setInstant(Instant.parse("2026-11-29T17:00:00Z"));
		this.mockMvc.perform(getStats(this.leader, this.groupA.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.totalTasks").value(4))
			.andExpect(jsonPath("$.summary.overdueCount").value(2))
			.andExpect(jsonPath("$.members[0].overdueCount").value(1))
			.andExpect(jsonPath("$.members[1].overdueCount").value(1))
			.andExpect(jsonPath("$.members[2].overdueCount").value(0));

		// Lùi Clock về 16:59:59Z ngày 2026-11-29 = 23:59:59+07:00 ngày 2026-11-29 -> chưa trễ hạn
		this.mutableClock.setInstant(Instant.parse("2026-11-29T16:59:59Z"));
		this.mockMvc.perform(getStats(this.leader, this.groupA.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.totalTasks").value(4))
			.andExpect(jsonPath("$.summary.overdueCount").value(0))
			.andExpect(jsonPath("$.members[0].overdueCount").value(0))
			.andExpect(jsonPath("$.members[1].overdueCount").value(0))
			.andExpect(jsonPath("$.members[2].overdueCount").value(0));
	}

	@Test
	void isolatesTaskStatsAcrossGroupsWithSharedMembers() throws Exception {
		// Nhóm A: 1 việc của leader (TODO quá hạn), 1 việc của memberA (DONE)
		insertTask(this.groupA.getId(), "Nhóm A - Leader", FIXED_VN_TODAY.minusDays(1), TaskStatus.TODO,
				this.leader.getId(), this.leader.getId(), FIXED_NOW);
		insertTask(this.groupA.getId(), "Nhóm A - MemberA", FIXED_VN_TODAY, TaskStatus.DONE,
				this.memberA.getId(), this.leader.getId(), FIXED_NOW);

		// Nhóm B: 2 việc của memberA (IN_PROGRESS quá hạn, TODO), 1 việc của leader (IN_PROGRESS)
		insertTask(this.groupB.getId(), "Nhóm B - MemberA 1", FIXED_VN_TODAY.minusDays(2), TaskStatus.IN_PROGRESS,
				this.memberA.getId(), this.memberA.getId(), FIXED_NOW);
		insertTask(this.groupB.getId(), "Nhóm B - MemberA 2", FIXED_VN_TODAY.plusDays(2), TaskStatus.TODO,
				this.memberA.getId(), this.memberA.getId(), FIXED_NOW);
		insertTask(this.groupB.getId(), "Nhóm B - Leader", FIXED_VN_TODAY.plusDays(1), TaskStatus.IN_PROGRESS,
				this.leader.getId(), this.memberA.getId(), FIXED_NOW);

		this.mockMvc.perform(getStats(this.leader, this.groupA.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.groupId").value(this.groupA.getId()))
			.andExpect(jsonPath("$.summary.totalTasks").value(2))
			.andExpect(jsonPath("$.summary.todoCount").value(1))
			.andExpect(jsonPath("$.summary.inProgressCount").value(0))
			.andExpect(jsonPath("$.summary.doneCount").value(1))
			.andExpect(jsonPath("$.summary.overdueCount").value(1))
			.andExpect(jsonPath("$.members", hasSize(3)))
			.andExpect(jsonPath("$.members[0].totalTasks").value(1))
			.andExpect(jsonPath("$.members[1].totalTasks").value(1))
			.andExpect(jsonPath("$.members[2].totalTasks").value(0));

		this.mockMvc.perform(getStats(this.memberA, this.groupB.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.groupId").value(this.groupB.getId()))
			.andExpect(jsonPath("$.summary.totalTasks").value(3))
			.andExpect(jsonPath("$.summary.todoCount").value(1))
			.andExpect(jsonPath("$.summary.inProgressCount").value(2))
			.andExpect(jsonPath("$.summary.doneCount").value(0))
			.andExpect(jsonPath("$.summary.overdueCount").value(1))
			.andExpect(jsonPath("$.members", hasSize(2)))
			.andExpect(jsonPath("$.members[0].userId").value(this.memberA.getId()))
			.andExpect(jsonPath("$.members[0].role").value("LEADER"))
			.andExpect(jsonPath("$.members[0].totalTasks").value(2))
			.andExpect(jsonPath("$.members[1].userId").value(this.leader.getId()))
			.andExpect(jsonPath("$.members[1].role").value("MEMBER"))
			.andExpect(jsonPath("$.members[1].totalTasks").value(1));
	}

	@Test
	void excludesRemovedMemberFromMembersWhileRetainingSummaryAndRevokingAccess() throws Exception {
		// leader: 1 IN_PROGRESS đúng hạn
		insertTask(this.groupA.getId(), "Việc leader", FIXED_VN_TODAY, TaskStatus.IN_PROGRESS,
				this.leader.getId(), this.leader.getId(), FIXED_NOW);
		// memberA (sẽ bị loại): 1 TODO quá hạn, 1 IN_PROGRESS tương lai, 1 DONE
		long removedMemberOverdueTaskId = insertTask(this.groupA.getId(), "Việc cũ 1", FIXED_VN_TODAY.minusDays(2),
				TaskStatus.TODO, this.memberA.getId(), this.leader.getId(), FIXED_NOW);
		insertTask(this.groupA.getId(), "Việc cũ 2", FIXED_VN_TODAY.plusDays(1), TaskStatus.IN_PROGRESS,
				this.memberA.getId(), this.leader.getId(), FIXED_NOW);
		insertTask(this.groupA.getId(), "Việc cũ 3", FIXED_VN_TODAY.minusDays(1), TaskStatus.DONE,
				this.memberA.getId(), this.leader.getId(), FIXED_NOW);

		// Loại memberA qua API #14
		this.mockMvc.perform(delete("/api/groups/{groupId}/members/{userId}",
				this.groupA.getId(), this.memberA.getId())
				.header(AUTHORIZATION, bearer(this.leader)))
			.andExpect(status().isNoContent());

		String statsJson = this.mockMvc.perform(getStats(this.leader, this.groupA.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.totalTasks").value(4))
			.andExpect(jsonPath("$.summary.todoCount").value(1))
			.andExpect(jsonPath("$.summary.inProgressCount").value(2))
			.andExpect(jsonPath("$.summary.doneCount").value(1))
			.andExpect(jsonPath("$.summary.overdueCount").value(1))
			.andExpect(jsonPath("$.members", hasSize(2)))
			.andExpect(jsonPath("$.members[*].userId", contains(
					this.leader.getId().intValue(),
					this.memberB.getId().intValue())))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		// Kiểm chứng summary - sum(members) đúng bằng số nhiệm vụ của người vừa bị loại
		JsonNode root = this.jsonMapper.readTree(statsJson);
		JsonNode summary = root.path("summary");
		long membersTotal = 0L;
		long membersTodo = 0L;
		long membersInProgress = 0L;
		long membersDone = 0L;
		long membersOverdue = 0L;
		for (JsonNode member : root.path("members")) {
			membersTotal += member.path("totalTasks").asLong();
			membersTodo += member.path("todoCount").asLong();
			membersInProgress += member.path("inProgressCount").asLong();
			membersDone += member.path("doneCount").asLong();
			membersOverdue += member.path("overdueCount").asLong();
		}
		assertThat(summary.path("totalTasks").asLong() - membersTotal).isEqualTo(3L);
		assertThat(summary.path("todoCount").asLong() - membersTodo).isEqualTo(1L);
		assertThat(summary.path("inProgressCount").asLong() - membersInProgress).isEqualTo(1L);
		assertThat(summary.path("doneCount").asLong() - membersDone).isEqualTo(1L);
		assertThat(summary.path("overdueCount").asLong() - membersOverdue).isEqualTo(1L);

		// Đối chiếu summary.totalTasks khớp totalItems của GET /api/groups/{groupId}/tasks (#23)
		this.mockMvc.perform(get("/api/groups/{groupId}/tasks", this.groupA.getId())
				.header(AUTHORIZATION, bearer(this.leader)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(4));

		// Người vừa bị loại gọi lại nhận 404 NOT_FOUND ngay lập tức
		assertProblemDetails(getStats(this.memberA, this.groupA.getId()), 404, "NOT_FOUND", "Không tìm thấy nhóm");

		// Phân công lại nhiệm vụ quá hạn lịch sử của người bị loại cho memberB qua API #21:
		// summary giữ nguyên, memberB tăng tương ứng và chênh lệch summary - sum(members) giảm đúng 1
		this.mockMvc.perform(patch("/api/groups/{groupId}/tasks/{taskId}/assignee",
				this.groupA.getId(), removedMemberOverdueTaskId)
				.header(AUTHORIZATION, bearer(this.leader))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"assigneeId\":" + this.memberB.getId() + "}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.assignee.id").value(this.memberB.getId()));

		String reassignedStatsJson = this.mockMvc.perform(getStats(this.leader, this.groupA.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.summary.totalTasks").value(4))
			.andExpect(jsonPath("$.summary.todoCount").value(1))
			.andExpect(jsonPath("$.summary.inProgressCount").value(2))
			.andExpect(jsonPath("$.summary.doneCount").value(1))
			.andExpect(jsonPath("$.summary.overdueCount").value(1))
			.andExpect(jsonPath("$.members", hasSize(2)))
			.andExpect(jsonPath("$.members[1].userId").value(this.memberB.getId()))
			.andExpect(jsonPath("$.members[1].totalTasks").value(1))
			.andExpect(jsonPath("$.members[1].todoCount").value(1))
			.andExpect(jsonPath("$.members[1].inProgressCount").value(0))
			.andExpect(jsonPath("$.members[1].doneCount").value(0))
			.andExpect(jsonPath("$.members[1].overdueCount").value(1))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		JsonNode reassignedRoot = this.jsonMapper.readTree(reassignedStatsJson);
		long reassignedMembersTotal = 0L;
		long reassignedMembersTodo = 0L;
		long reassignedMembersOverdue = 0L;
		for (JsonNode member : reassignedRoot.path("members")) {
			reassignedMembersTotal += member.path("totalTasks").asLong();
			reassignedMembersTodo += member.path("todoCount").asLong();
			reassignedMembersOverdue += member.path("overdueCount").asLong();
		}
		assertThat(reassignedRoot.path("summary").path("totalTasks").asLong() - reassignedMembersTotal).isEqualTo(2L);
		assertThat(reassignedRoot.path("summary").path("todoCount").asLong() - reassignedMembersTodo).isEqualTo(0L);
		assertThat(reassignedRoot.path("summary").path("overdueCount").asLong() - reassignedMembersOverdue)
			.isEqualTo(0L);
	}

	@Test
	void ordersMembersLikeGroupMembersEndpointIncludingEqualJoinedAt() throws Exception {
		WorkGroup orderGroup = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm kiểm tra thứ tự", null));
		User earliestMember = saveUser("Vào sớm nhất", "earliest41@example.com");
		User tieMemberFirst = saveUser("Hòa giờ 1", "tie141@example.com");
		User tieMemberSecond = saveUser("Hòa giờ 2", "tie241@example.com");
		User latestLeader = saveUser("Trưởng nhóm vào sau", "leaderlate41@example.com");

		GroupMember gmEarliest = this.groupMemberRepository
			.saveAndFlush(new GroupMember(orderGroup, earliestMember, GroupRole.MEMBER));
		GroupMember gmTieFirst = this.groupMemberRepository
			.saveAndFlush(new GroupMember(orderGroup, tieMemberFirst, GroupRole.MEMBER));
		GroupMember gmTieSecond = this.groupMemberRepository
			.saveAndFlush(new GroupMember(orderGroup, tieMemberSecond, GroupRole.MEMBER));
		GroupMember gmLeaderLate = this.groupMemberRepository
			.saveAndFlush(new GroupMember(orderGroup, latestLeader, GroupRole.LEADER));

		assertThat(gmTieFirst.getId()).isLessThan(gmTieSecond.getId());

		Instant tEarliest = Instant.parse("2026-11-01T08:00:00Z");
		Instant tTie = Instant.parse("2026-11-02T09:00:00Z");
		Instant tLatest = Instant.parse("2026-11-05T10:00:00Z");
		this.jdbcTemplate.update("UPDATE group_members SET joined_at = ? WHERE id = ?",
				Timestamp.from(tEarliest), gmEarliest.getId());
		this.jdbcTemplate.update("UPDATE group_members SET joined_at = ? WHERE id = ?",
				Timestamp.from(tTie), gmTieFirst.getId());
		this.jdbcTemplate.update("UPDATE group_members SET joined_at = ? WHERE id = ?",
				Timestamp.from(tTie), gmTieSecond.getId());
		this.jdbcTemplate.update("UPDATE group_members SET joined_at = ? WHERE id = ?",
				Timestamp.from(tLatest), gmLeaderLate.getId());

		String membersJson = this.mockMvc.perform(get("/api/groups/{groupId}/members", orderGroup.getId())
				.header(AUTHORIZATION, bearer(latestLeader)))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		String statsJson = this.mockMvc.perform(getStats(latestLeader, orderGroup.getId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.members[*].userId", contains(
					latestLeader.getId().intValue(),
					earliestMember.getId().intValue(),
					tieMemberFirst.getId().intValue(),
					tieMemberSecond.getId().intValue())))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		List<Long> memberEndpointIds = this.jsonMapper.readTree(membersJson)
			.valueStream()
			.map((node) -> node.path("userId").asLong())
			.toList();
		List<Long> statsEndpointIds = this.jsonMapper.readTree(statsJson)
			.path("members")
			.valueStream()
			.map((node) -> node.path("userId").asLong())
			.toList();
		assertThat(statsEndpointIds).isEqualTo(memberEndpointIds);
	}

	@Test
	void enforcesErrorOrder401Then400Then404AndRejectsUnsupportedMethod() throws Exception {
		// 401 UNAUTHORIZED (ưu tiên trước cả 400 khi groupId không phải số)
		assertProblemDetails(get(STATS_PATH, this.groupA.getId()), 401, "UNAUTHORIZED", null);
		assertProblemDetails(get(STATS_PATH, "abc"), 401, "UNAUTHORIZED", null);
		assertProblemDetails(get(STATS_PATH, this.groupA.getId()).header(AUTHORIZATION, "Bearer sai-dinh-dang"),
				401, "UNAUTHORIZED", null);

		Instant now = Instant.now();
		JwtClaimsSet expiredClaims = JwtClaimsSet.builder()
			.subject(this.leader.getId().toString())
			.issuedAt(now.minus(Duration.ofDays(2)))
			.expiresAt(now.minus(Duration.ofDays(1)))
			.build();
		String expiredToken = this.jwtEncoder
			.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), expiredClaims))
			.getTokenValue();
		assertProblemDetails(get(STATS_PATH, this.groupA.getId()).header(AUTHORIZATION, "Bearer " + expiredToken),
				401, "UNAUTHORIZED", null);

		// 400 BAD_REQUEST (kể cả khi gọi bởi người ngoài nhóm -> 400 ưu tiên trước 404)
		assertProblemDetails(get(STATS_PATH, "abc").header(AUTHORIZATION, bearer(this.leader)),
				400, "BAD_REQUEST", null);
		assertProblemDetails(get(STATS_PATH, "1.5").header(AUTHORIZATION, bearer(this.outsider)),
				400, "BAD_REQUEST", null);
		assertProblemDetails(get(STATS_PATH, "99999999999999999999999").header(AUTHORIZATION, bearer(this.leader)),
				400, "BAD_REQUEST", null);

		// 404 NOT_FOUND (không rò rỉ tên nhóm)
		String outsiderBody = assertProblemDetails(getStats(this.outsider, this.groupA.getId()),
				404, "NOT_FOUND", "Không tìm thấy nhóm");
		assertThat(outsiderBody).doesNotContain("Đồ án CNPM");

		String otherGroupBody = assertProblemDetails(getStats(this.memberB, this.groupB.getId()),
				404, "NOT_FOUND", "Không tìm thấy nhóm");
		assertThat(otherGroupBody).doesNotContain("Phát triển Web");

		assertProblemDetails(getStats(this.leader, 999999L), 404, "NOT_FOUND", "Không tìm thấy nhóm");
		assertProblemDetails(getStats(this.leader, 0L), 404, "NOT_FOUND", "Không tìm thấy nhóm");
		assertProblemDetails(getStats(this.leader, -1L), 404, "NOT_FOUND", "Không tìm thấy nhóm");

		// 405 METHOD_NOT_ALLOWED
		assertProblemDetails(post(STATS_PATH, this.groupA.getId()).header(AUTHORIZATION, bearer(this.leader)),
				405, "METHOD_NOT_ALLOWED", null);
	}

	@Test
	void executesFixedNumberOfQueriesWithoutNPlusOne() throws Exception {
		// Làm ấm
		this.mockMvc.perform(getStats(this.leader, this.groupA.getId())).andExpect(status().isOk());

		// Nhóm nhỏ (3 thành viên, 2 nhiệm vụ)
		insertTask(this.groupA.getId(), "Nhiệm vụ nhỏ 1", FIXED_VN_TODAY, TaskStatus.TODO,
				this.leader.getId(), this.leader.getId(), FIXED_NOW);
		insertTask(this.groupA.getId(), "Nhiệm vụ nhỏ 2", FIXED_VN_TODAY.minusDays(1), TaskStatus.IN_PROGRESS,
				this.memberA.getId(), this.leader.getId(), FIXED_NOW);

		long smallCount = countPreparedStatements(
				() -> this.mockMvc.perform(getStats(this.leader, this.groupA.getId())).andExpect(status().isOk()));

		// Nhóm lớn: 11 thành viên hiện tại (1 trưởng nhóm + 10 thành viên), 2 người đã rời nhóm và 22 nhiệm vụ
		WorkGroup largeGroup = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm lớn", "Kiểm tra hiệu năng"));
		this.groupMemberRepository.saveAndFlush(new GroupMember(largeGroup, this.leader, GroupRole.LEADER));
		for (int i = 0; i < 10; i++) {
			User user = saveUser("Thành viên " + i, "scale" + i + "@example.com");
			this.groupMemberRepository.saveAndFlush(new GroupMember(largeGroup, user, GroupRole.MEMBER));
			for (int j = 0; j < 2; j++) {
				TaskStatus status = TaskStatus.values()[(i + j) % 3];
				insertTask(largeGroup.getId(), "Task " + i + "-" + j, FIXED_VN_TODAY.plusDays(j - 1), status,
						user.getId(), this.leader.getId(), FIXED_NOW);
			}
		}
		for (int i = 0; i < 2; i++) {
			User former = saveUser("Cựu thành viên " + i, "former" + i + "@example.com");
			insertTask(largeGroup.getId(), "Historical " + i, FIXED_VN_TODAY.minusDays(i + 1), TaskStatus.TODO,
					former.getId(), this.leader.getId(), FIXED_NOW);
		}

		long largeCount = countPreparedStatements(
				() -> this.mockMvc.perform(getStats(this.leader, largeGroup.getId())).andExpect(status().isOk()));

		assertThat(smallCount).isEqualTo(3L);
		assertThat(largeCount).isEqualTo(3L);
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

	private User saveUser(String fullName, String email) {
		return this.userRepository.saveAndFlush(new User(fullName, email, "$2a$10$hash"));
	}

	private long insertTask(long groupId, String title, LocalDate dueDate, TaskStatus status,
			long assigneeId, long creatorId, Instant timestamp) {
		Timestamp ts = Timestamp.from(timestamp);
		Long id = this.jdbcTemplate.queryForObject("""
				INSERT INTO tasks (group_id, title, description, due_date, status, assignee_id, creator_id, created_at, updated_at)
				VALUES (?, ?, NULL, ?, ?, ?, ?, ?, ?)
				RETURNING id""",
				Long.class, groupId, title, Date.valueOf(dueDate), status.name(), assigneeId, creatorId, ts, ts);
		assertThat(id).isNotNull();
		return id;
	}

	private String assertProblemDetails(MockHttpServletRequestBuilder request, int expectedStatus,
			String expectedCode, String expectedDetail) throws Exception {
		var actions = this.mockMvc.perform(request)
			.andExpect(status().is(expectedStatus))
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.status").value(expectedStatus))
			.andExpect(jsonPath("$.code").value(expectedCode))
			.andExpect(jsonPath("$.detail", not(blankOrNullString())))
			.andExpect(jsonPath("$.errors").doesNotExist());
		if (expectedDetail != null) {
			actions.andExpect(jsonPath("$.detail").value(expectedDetail));
		}
		return actions.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	private MockHttpServletRequestBuilder getStats(User user, long groupId) {
		return get(STATS_PATH, groupId).header(AUTHORIZATION, bearer(user));
	}

	private String bearer(User user) {
		return "Bearer " + this.jwtTokenService.issueAccessToken(user).getTokenValue();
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
