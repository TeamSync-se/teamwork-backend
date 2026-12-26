package com.teamwork.backend.common.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import com.jayway.jsonpath.JsonPath;
import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.ai.AiSummaryService;
import com.teamwork.backend.user.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Bộ dữ liệu mẫu (#33) trên PostgreSQL thật: nội dung, chạy lại, xung đột, rollback và đọc lại qua các API hiện có.
 */
@SpringBootTest(properties = { "app.demo.seed.enabled=true", "app.demo.seed.password=" + DemoSeederTests.PASSWORD,
		"app.notifications.deadline-scan-delay=PT24H" })
@ActiveProfiles("demo")
@AutoConfigureMockMvc
@RecordApplicationEvents
@ExtendWith(OutputCaptureExtension.class)
@Import({ TestcontainersConfiguration.class, DemoSeederTests.ClockConfig.class })
class DemoSeederTests {

	static final String PASSWORD = "mat-khau-gia-cho-test";

	private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

	/** 01:30 ngày 25/12 ở Việt Nam, trong khi ngày UTC vẫn là 24/12. */
	private static final Instant NOW = Instant.parse("2026-12-24T18:30:00Z");

	private static final AtomicReference<Instant> CURRENT = new AtomicReference<>(NOW);

	private static final List<String> SEEDED_TABLES = List.of("users", "work_groups", "group_members", "messages",
			"tasks", "meetings", "meeting_participants", "meeting_time_slots", "meeting_votes", "invitations",
			"demo_seed_history");

	@Autowired
	private DemoSeeder seeder;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private AiSummaryService aiSummaryService;

	@MockitoBean
	private S3Client s3Client;

	@BeforeEach
	void emptyDatabase() {
		CURRENT.set(NOW);
		this.jdbc.execute("TRUNCATE users, work_groups, demo_seed_history CASCADE");
	}

	@AfterEach
	void dropFailureTriggers() {
		this.jdbc.execute("DROP TRIGGER IF EXISTS demo_test_failure ON invitations");
		this.jdbc.execute("DROP TRIGGER IF EXISTS demo_test_failure ON demo_seed_history");
	}

	@Test
	void createsAccountsAndGroupsWithRolesPerGroup() {
		seed();

		assertThat(count("users")).isEqualTo(5);
		assertThat(this.jdbc.queryForList("""
				SELECT split_part(u.email, '@', 1) || ':' || g.name || ':' || m.role
				FROM group_members m JOIN users u ON u.id = m.user_id JOIN work_groups g ON g.id = m.group_id
				""", String.class)).containsExactlyInAnyOrder("an:" + DemoSeeder.GROUP_A + ":LEADER",
				"binh:" + DemoSeeder.GROUP_A + ":MEMBER", "chi:" + DemoSeeder.GROUP_A + ":MEMBER",
				"binh:" + DemoSeeder.GROUP_B + ":LEADER", "an:" + DemoSeeder.GROUP_B + ":MEMBER",
				"dung:" + DemoSeeder.GROUP_B + ":MEMBER");
		assertThat(this.jdbc.queryForList("SELECT email FROM users", String.class))
			.allSatisfy((email) -> assertThat(email).isEqualTo(User.normalizeEmail(email)).endsWith("example.com"));
	}

	@Test
	void seededRowsFollowBusinessRules() {
		seed();

		// Mỗi truy vấn đếm số dòng vi phạm một quy tắc.
		assertNoRows("tin nhắn của người ngoài nhóm hoặc quá dài", """
				SELECT 1 FROM messages x WHERE length(content) > 2000 OR NOT EXISTS (
					SELECT 1 FROM group_members m WHERE m.group_id = x.group_id AND m.user_id = x.sender_id)
				""");
		assertNoRows("người tạo nhiệm vụ không phải LEADER", """
				SELECT 1 FROM tasks t WHERE NOT EXISTS (SELECT 1 FROM group_members m
					WHERE m.group_id = t.group_id AND m.user_id = t.creator_id AND m.role = 'LEADER')
				""");
		assertNoRows("người phụ trách ngoài nhóm", """
				SELECT 1 FROM tasks t WHERE NOT EXISTS (SELECT 1 FROM group_members m
					WHERE m.group_id = t.group_id AND m.user_id = t.assignee_id)
				""");
		assertNoRows("người tham gia ngoài nhóm", """
				SELECT 1 FROM meeting_participants p JOIN meetings t ON t.id = p.meeting_id WHERE NOT EXISTS (
					SELECT 1 FROM group_members m WHERE m.group_id = t.group_id AND m.user_id = p.user_id)
				""");
		assertNoRows("người tạo không có trong danh sách tham gia", """
				SELECT 1 FROM meetings t WHERE NOT EXISTS (SELECT 1 FROM meeting_participants p
					WHERE p.meeting_id = t.id AND p.user_id = t.creator_id)
				""");
		assertNoRows("phiếu của người không được mời", """
				SELECT 1 FROM meeting_votes v JOIN meeting_time_slots s ON s.id = v.slot_id WHERE NOT EXISTS (
					SELECT 1 FROM meeting_participants p WHERE p.meeting_id = s.meeting_id AND p.user_id = v.user_id)
				""");
		assertNoRows("số khung giờ ngoài 1–20", """
				SELECT 1 FROM meetings t
				WHERE (SELECT COUNT(*) FROM meeting_time_slots s WHERE s.meeting_id = t.id) NOT BETWEEN 1 AND 20
				""");
		assertNoRows("lời mời không do LEADER gửi hoặc người nhận đã trong nhóm", """
				SELECT 1 FROM invitations i WHERE i.status <> 'PENDING' OR i.role <> 'MEMBER'
					OR NOT EXISTS (SELECT 1 FROM group_members m
						WHERE m.group_id = i.group_id AND m.user_id = i.inviter_id AND m.role = 'LEADER')
					OR EXISTS (SELECT 1 FROM group_members m JOIN users u ON u.id = m.user_id
						WHERE u.email = i.invitee_email)
				""");
		assertThat(this.jdbc.queryForList("SELECT DISTINCT status FROM tasks", String.class))
			.containsExactlyInAnyOrder("TODO", "IN_PROGRESS", "DONE");
		assertThat(this.jdbc.queryForObject("SELECT COUNT(DISTINCT group_id) FROM tasks", Long.class)).isEqualTo(2);
		assertThat(this.jdbc.queryForObject("SELECT COUNT(DISTINCT assignee_id) FROM tasks", Long.class))
			.isGreaterThan(1);
		assertThat(this.jdbc.queryForObject("SELECT COUNT(*) FROM invitations WHERE invitee_email = ?", Long.class,
				DemoSeeder.EM)).isEqualTo(1);
		for (String table : List.of("resources", "thread_messages", "notifications")) {
			assertThat(count(table)).as(table).isZero();
		}
	}

	/** Trước và sau nửa đêm giờ Việt Nam, và lúc ngày UTC trùng ngày Việt Nam. */
	@ParameterizedTest
	@CsvSource({ "2026-12-24T16:59:59Z,2026-12-24", "2026-12-24T17:00:00Z,2026-12-25",
			"2026-12-25T05:00:00Z,2026-12-25" })
	void datesAreRelativeToVietnamToday(Instant now, LocalDate today) {
		CURRENT.set(now);
		seed();

		assertThat(openDueDates()).contains(today.minusDays(1), today, today.plusDays(7));
		assertNoRows("mốc lịch sử nằm trong tương lai hoặc trước lúc tạo", """
				SELECT 1 FROM tasks WHERE updated_at > ? OR updated_at < created_at
				UNION ALL SELECT 1 FROM meetings WHERE updated_at > ? OR updated_at < created_at
				UNION ALL SELECT 1 FROM messages WHERE created_at > ?
				UNION ALL SELECT 1 FROM meeting_votes WHERE created_at > ?
				""", utc(now), utc(now), utc(now), utc(now));
		assertNoRows("nhiệm vụ tạo sau hạn", """
				SELECT 1 FROM tasks WHERE (created_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date > due_date
				""");
		assertNoRows("khung giờ đang bình chọn không ở tương lai", """
				SELECT 1 FROM meetings m JOIN meeting_time_slots s ON s.meeting_id = m.id
				WHERE m.status = 'VOTING' AND s.start_time <= ?
				""", utc(now));
		assertThat(this.jdbc.queryForObject("""
				SELECT COUNT(*) FROM meetings m JOIN meeting_time_slots s ON s.id = m.confirmed_slot_id
				WHERE s.start_time > ? AND m.external_link ~ '^https?://'
				""", Long.class, utc(now))).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("""
				SELECT COUNT(*) FROM meetings m JOIN meeting_time_slots s ON s.id = m.confirmed_slot_id
				WHERE s.end_time < ? AND m.updated_at < s.start_time
				""", Long.class, utc(now))).isEqualTo(1);
		assertThat(this.jdbc.queryForObject("SELECT created_at FROM invitations", OffsetDateTime.class).toInstant())
			.isEqualTo(now);
		assertThat(this.jdbc.queryForObject("SELECT expires_at FROM invitations", OffsetDateTime.class).toInstant())
			.isEqualTo(now.plus(7, ChronoUnit.DAYS));
	}

	@Test
	void runningAgainKeepsUserChangesAndDeletions() {
		seed();
		this.jdbc.update("UPDATE users SET password_hash = 'da-doi', full_name = 'Tên mới' WHERE email = ?",
				DemoSeeder.AN);
		this.jdbc.update("UPDATE invitations SET status = 'DECLINED'");
		this.jdbc.update("DELETE FROM meeting_votes");
		this.jdbc.update("DELETE FROM tasks WHERE status = 'DONE'");
		this.jdbc.update("DELETE FROM work_groups WHERE name = ?", DemoSeeder.GROUP_B);
		Map<String, List<Map<String, Object>>> before = snapshot();

		CURRENT.set(NOW.plus(10, ChronoUnit.DAYS));
		seed();

		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	void deletingAllSampleDataDoesNotTriggerNewSeed() {
		seed();
		this.jdbc.execute("TRUNCATE users, work_groups CASCADE");

		seed();

		assertThat(count("users")).isZero();
		assertThat(count("demo_seed_history")).isEqualTo(1);
	}

	@Test
	void concurrentStartupsCreateOneDataset() {
		CompletableFuture.allOf(CompletableFuture.runAsync(this::seed), CompletableFuture.runAsync(this::seed)).join();

		assertThat(count("users")).isEqualTo(5);
		assertThat(count("demo_seed_history")).isEqualTo(1);
	}

	@Test
	void keepsUnrelatedData() {
		insertUser("nguoi-khac@example.com");

		seed();

		assertThat(count("users")).isEqualTo(6);
		assertThat(this.jdbc.queryForObject("SELECT password_hash FROM users WHERE email = 'nguoi-khac@example.com'",
				String.class)).isEqualTo("co-san");
	}

	@Test
	void stopsWhenSampleEmailBelongsToExistingAccount() {
		insertUser(DemoSeeder.CHI);
		Map<String, List<Map<String, Object>>> before = snapshot();

		assertThatIllegalStateException().isThrownBy(this::seed).withMessageContaining(DemoSeeder.CHI);

		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	void stopsWhenSampleEmailAlreadyInvited() {
		long inviter = insertUser("nguoi-khac@example.com");
		long group = this.jdbc.queryForObject("INSERT INTO work_groups (name) VALUES ('Nhóm có sẵn') RETURNING id",
				Long.class);
		this.jdbc.update("""
				INSERT INTO invitations (group_id, inviter_id, invitee_email, expires_at)
				VALUES (?, ?, ?, now() + INTERVAL '7 days')
				""", group, inviter, DemoSeeder.EM);

		assertThatIllegalStateException().isThrownBy(this::seed).withMessageContaining(DemoSeeder.EM);

		assertThat(count("users")).isEqualTo(1);
		assertThat(count("demo_seed_history")).isZero();
	}

	/** Lỗi ở lệnh ghi cuối cùng (lời mời), hoặc chỉ khi commit; cả hai đều phải hoàn tác hết. */
	@ParameterizedTest
	@ValueSource(strings = { "CREATE TRIGGER demo_test_failure BEFORE INSERT ON invitations",
			"CREATE CONSTRAINT TRIGGER demo_test_failure AFTER INSERT ON demo_seed_history DEFERRABLE INITIALLY DEFERRED" })
	void rollsBackEverythingOnFailureThenSucceeds(String createTrigger) {
		insertUser("nguoi-khac@example.com");
		Map<String, List<Map<String, Object>>> before = snapshot();
		this.jdbc.execute("""
				CREATE OR REPLACE FUNCTION demo_test_failure() RETURNS trigger LANGUAGE plpgsql AS
				$$ BEGIN RAISE EXCEPTION 'loi-gia-lap'; END $$
				""");
		this.jdbc.execute(createTrigger + " FOR EACH ROW EXECUTE FUNCTION demo_test_failure()");

		assertThatThrownBy(this::seed).hasStackTraceContaining("loi-gia-lap");
		assertThat(snapshot()).isEqualTo(before);

		dropFailureTriggers();
		seed();
		assertThat(count("users")).isEqualTo(6);
		assertThat(count("invitations")).isEqualTo(1);
		assertThat(count("demo_seed_history")).isEqualTo(1);
	}

	@Test
	void doesNotCallExternalServicesPublishEventsOrLogPassword(ApplicationEvents events, CapturedOutput output) {
		seed();

		verifyNoInteractions(this.aiSummaryService, this.s3Client);
		assertThat(events.stream()
			.map((event) -> (event instanceof PayloadApplicationEvent<?> payload) ? payload.getPayload() : event)
			.filter((event) -> event.getClass().getName().startsWith("com.teamwork"))).isEmpty();
		String hash = this.jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class,
				DemoSeeder.AN);
		assertThat(hash).isNotEqualTo(PASSWORD);
		assertThat(output).contains("Đã tạo bộ dữ liệu mẫu").doesNotContain(PASSWORD).doesNotContain(hash);
	}

	@Test
	void allAccountsLogInAndSeeOnlyTheirGroups() throws Exception {
		seed();
		long groupA = groupId(DemoSeeder.GROUP_A);
		long groupB = groupId(DemoSeeder.GROUP_B);

		getAs(DemoSeeder.AN, "/api/groups").andExpect(jsonPath("$[*].name",
				containsInAnyOrder(DemoSeeder.GROUP_A, DemoSeeder.GROUP_B)));
		getAs(DemoSeeder.BINH, "/api/groups").andExpect(jsonPath("$", hasSize(2)));
		getAs(DemoSeeder.EM, "/api/groups").andExpect(jsonPath("$", empty()));
		getAs(DemoSeeder.CHI, "/api/groups/" + groupA + "/tasks").andExpect(status().isOk());
		getAs(DemoSeeder.DUNG, "/api/groups/" + groupB + "/tasks").andExpect(status().isOk());
		for (String path : List.of("/messages", "/tasks", "/meetings")) {
			getAs(DemoSeeder.CHI, "/api/groups/" + groupB + path).andExpect(status().isNotFound());
			getAs(DemoSeeder.DUNG, "/api/groups/" + groupA + path).andExpect(status().isNotFound());
			getAs(DemoSeeder.EM, "/api/groups/" + groupA + path).andExpect(status().isNotFound());
		}
	}

	@Test
	void messagesFillMoreThanOnePage() throws Exception {
		seed();
		String path = "/api/groups/" + groupId(DemoSeeder.GROUP_A) + "/messages?size=20&page=";

		getAs(DemoSeeder.CHI, path + 0).andExpect(jsonPath("$.items", hasSize(20)))
			.andExpect(jsonPath("$.totalItems").value(25))
			.andExpect(jsonPath("$.totalPages").value(2));
		getAs(DemoSeeder.CHI, path + 1).andExpect(jsonPath("$.items", hasSize(5)));
		assertThat(this.jdbc.queryForObject("SELECT COUNT(DISTINCT group_id) FROM messages", Long.class)).isEqualTo(2);
	}

	@Test
	void dashboardOfAccountInBothGroupsHasDataInEveryBlock() throws Exception {
		seed();
		long groupA = groupId(DemoSeeder.GROUP_A);
		long groupB = groupId(DemoSeeder.GROUP_B);
		LocalDate today = LocalDate.ofInstant(NOW, VIETNAM_ZONE);

		getAs(DemoSeeder.AN, "/api/dashboard").andExpect(jsonPath("$.tasks.totalItems").value(4))
			.andExpect(jsonPath("$.tasks.items[*].dueDate",
					contains(today.minusDays(1).toString(), today.toString(), today.plusDays(7).toString(),
							today.plusDays(10).toString())))
			.andExpect(jsonPath("$.upcomingDeadlines.totalItems").value(2))
			.andExpect(jsonPath("$.upcomingDeadlines.items[*].dueDate",
					contains(today.minusDays(1).toString(), today.toString())))
			.andExpect(jsonPath("$.upcomingMeetings.totalItems").value(2))
			.andExpect(jsonPath("$.upcomingMeetings.items[*].status", contains("CONFIRMED", "VOTING")));
		for (long group : new long[] { groupA, groupB }) {
			getAs(DemoSeeder.AN, "/api/dashboard?groupId=" + group)
				.andExpect(jsonPath("$.tasks.totalItems").value(2))
				.andExpect(jsonPath("$.upcomingDeadlines.totalItems").value(1))
				.andExpect(jsonPath("$.upcomingMeetings.totalItems").value(1))
				.andExpect(jsonPath("$..groupId", everyItem(is((int) group))));
		}
		getAs(DemoSeeder.CHI, "/api/dashboard?groupId=" + groupB).andExpect(status().isNotFound());
	}

	@Test
	void accountWithoutGroupHasEmptyDashboardAndPendingInvitation() throws Exception {
		seed();
		long groupA = groupId(DemoSeeder.GROUP_A);

		getAs(DemoSeeder.EM, "/api/dashboard").andExpect(status().isOk())
			.andExpect(jsonPath("$.tasks.items", empty()))
			.andExpect(jsonPath("$.tasks.totalItems").value(0))
			.andExpect(jsonPath("$.tasks.totalPages").value(0))
			.andExpect(jsonPath("$.upcomingDeadlines.items", empty()))
			.andExpect(jsonPath("$.upcomingDeadlines.totalItems").value(0))
			.andExpect(jsonPath("$.upcomingMeetings.items", empty()))
			.andExpect(jsonPath("$.upcomingMeetings.totalItems").value(0));
		getAs(DemoSeeder.EM, "/api/invitations").andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].group.id").value(groupA));
		getAs(DemoSeeder.CHI, "/api/invitations").andExpect(jsonPath("$", empty()));
		getAs(DemoSeeder.EM, "/api/dashboard?groupId=" + groupA).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void meetingApisReadSampleVotesAndSuggestion() throws Exception {
		seed();
		String meetings = "/api/groups/" + groupId(DemoSeeder.GROUP_A) + "/meetings";
		long voting = this.jdbc.queryForObject("SELECT id FROM meetings WHERE status = 'VOTING'", Long.class);

		getAs(DemoSeeder.BINH, meetings + "?status=VOTING").andExpect(jsonPath("$.items[0].hasMyVote").value(true));
		getAs(DemoSeeder.CHI, meetings + "?status=VOTING").andExpect(jsonPath("$.items[0].hasMyVote").value(false));
		getAs(DemoSeeder.CHI, meetings + "/" + voting + "/votes").andExpect(jsonPath("$.totalInvited").value(3))
			.andExpect(jsonPath("$.totalVoted").value(2))
			.andExpect(jsonPath("$.mySelectedSlotIds", empty()))
			.andExpect(jsonPath("$.timeSlots[*].voteCount", contains(1, 2, 0)))
			.andExpect(jsonPath("$.timeSlots[*].isSuggested", contains(false, true, false)));
	}

	@Test
	void apisStillCreateNewRowsAfterSeed() throws Exception {
		seed();
		long groupA = groupId(DemoSeeder.GROUP_A);
		long chi = this.jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, DemoSeeder.CHI);

		postAs(DemoSeeder.AN, "/api/groups", "{\"name\":\"Nhóm mới\"}").andExpect(status().isCreated());
		postAs(DemoSeeder.AN, "/api/groups/" + groupA + "/messages", "{\"content\":\"Tin mới\"}")
			.andExpect(status().isCreated());
		postAs(DemoSeeder.AN, "/api/groups/" + groupA + "/tasks",
				"{\"title\":\"Việc mới\",\"dueDate\":\"2027-01-05\",\"assigneeId\":" + chi + "}")
			.andExpect(status().isCreated());
		postAs(DemoSeeder.AN, "/api/groups/" + groupA + "/meetings",
				"{\"title\":\"Họp mới\",\"timeSlots\":[{\"startTime\":\"2027-01-05T02:00:00Z\",\"endTime\":\"2027-01-05T03:00:00Z\"}]}")
			.andExpect(status().isCreated());
		postAs(DemoSeeder.AN, "/api/groups/" + groupA + "/invitations", "{\"email\":\"" + DemoSeeder.DUNG + "\"}")
			.andExpect(status().isCreated());
	}

	@Test
	void migrationOnlyCreatesMarkerTable() {
		assertThat(this.jdbc.queryForList("""
				SELECT column_name || ':' || data_type || ':' || is_nullable FROM information_schema.columns
				WHERE table_name = 'demo_seed_history' ORDER BY ordinal_position
				""", String.class)).containsExactly("id:bigint:NO", "seed_key:character varying:NO",
				"completed_at:timestamp with time zone:NO");
	}

	private void seed() {
		this.seeder.run(null);
	}

	private ResultActions getAs(String email, String path) throws Exception {
		return this.mockMvc.perform(get(path).header(AUTHORIZATION, bearer(email)));
	}

	private ResultActions postAs(String email, String path, String body) throws Exception {
		return this.mockMvc.perform(post(path).header(AUTHORIZATION, bearer(email))
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	private String bearer(String email) throws Exception {
		String response = this.mockMvc
			.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return "Bearer " + JsonPath.read(response, "$.accessToken");
	}

	private long groupId(String name) {
		return this.jdbc.queryForObject("SELECT id FROM work_groups WHERE name = ?", Long.class, name);
	}

	private long insertUser(String email) {
		return this.jdbc.queryForObject(
				"INSERT INTO users (full_name, email, password_hash) VALUES ('Người có sẵn', ?, 'co-san') RETURNING id",
				Long.class, email);
	}

	private List<LocalDate> openDueDates() {
		return this.jdbc.queryForList("SELECT due_date FROM tasks WHERE status <> 'DONE'", LocalDate.class);
	}

	private long count(String table) {
		return this.jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
	}

	private void assertNoRows(String violation, String sql, Object... args) {
		assertThat(this.jdbc.queryForList(sql, args)).as(violation).isEmpty();
	}

	private Map<String, List<Map<String, Object>>> snapshot() {
		return SEEDED_TABLES.stream()
			.collect(Collectors.toMap((table) -> table,
					(table) -> this.jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id")));
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ClockConfig {

		@Bean
		@Primary
		Clock testClock() {
			return new Clock() {

				@Override
				public ZoneId getZone() {
					return VIETNAM_ZONE;
				}

				@Override
				public Clock withZone(ZoneId zone) {
					return Clock.fixed(instant(), zone);
				}

				@Override
				public Instant instant() {
					return CURRENT.get();
				}

			};
		}

	}

}
