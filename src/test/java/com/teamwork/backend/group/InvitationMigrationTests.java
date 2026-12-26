package com.teamwork.backend.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import com.teamwork.backend.TestcontainersConfiguration;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Cấu trúc bảng {@code invitations}, ràng buộc và chỉ mục trên PostgreSQL 17, theo PA03 mục 4.2.4 (issue #13; cột
 * {@code expires_at} ở issue #35).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class InvitationMigrationTests {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private Flyway flyway;

	@Autowired
	private DataSource dataSource;

	private Long leaderId;

	private Long groupId;

	private Long otherGroupId;

	@BeforeEach
	void setUpFixtures() {
		cleanDatabase();
		this.leaderId = insertUser("Nguyễn Minh Tuấn", "leader@example.com");
		this.groupId = insertGroup("Đồ án CNPM");
		this.otherGroupId = insertGroup("Nhóm khác");
	}

	/** Các lớp test khác dùng chung CSDL và xóa bảng {@code users}; lời mời còn lại sẽ chặn việc đó. */
	@AfterEach
	void cleanDatabase() {
		this.jdbcTemplate.update("DELETE FROM invitations");
		this.jdbcTemplate.update("DELETE FROM group_members");
		this.jdbcTemplate.update("DELETE FROM work_groups");
		this.jdbcTemplate.update("DELETE FROM users");
	}

	@Test
	void createsInvitationsTableWithExpectedColumnsAndDefaults() {
		assertThat(this.flyway.info().pending()).isEmpty();

		List<Map<String, Object>> columns = this.jdbcTemplate.queryForList("""
				SELECT column_name, data_type, character_maximum_length, is_nullable
				FROM information_schema.columns
				WHERE table_schema = 'public' AND table_name = 'invitations'
				ORDER BY ordinal_position
				""");

		assertThat(columns).hasSize(8);
		assertColumn(columns.get(0), "id", "bigint", null);
		assertColumn(columns.get(1), "group_id", "bigint", null);
		assertColumn(columns.get(2), "inviter_id", "bigint", null);
		assertColumn(columns.get(3), "invitee_email", "character varying", 255);
		assertColumn(columns.get(4), "role", "character varying", 20);
		assertColumn(columns.get(5), "status", "character varying", 20);
		assertColumn(columns.get(6), "created_at", "timestamp with time zone", null);
		assertColumn(columns.get(7), "expires_at", "timestamp with time zone", null);

		Long invitationId = insertInvitation(this.groupId, "member@example.com");
		Map<String, Object> saved = this.jdbcTemplate
			.queryForMap("SELECT role, status, created_at FROM invitations WHERE id = ?", invitationId);
		assertThat(saved).containsEntry("role", "MEMBER").containsEntry("status", "PENDING");
		assertThat(saved.get("created_at")).isNotNull();
	}

	/** Email người được mời không là khóa ngoại (PA03), nên lưu được cả email chưa có tài khoản cho #34. */
	@Test
	void inviteeEmailIsNotForeignKeyToUsers() {
		Long invitationId = insertInvitation(this.groupId, "chua-dang-ky@example.com");

		assertThat(invitationId).isNotNull();
	}

	@Test
	void enforcesRoleAndStatusCheckConstraints() {
		Long invitationId = insertInvitation(this.groupId, "member@example.com");

		for (String status : List.of("ACCEPTED", "DECLINED", "REVOKED", "EXPIRED", "PENDING")) {
			this.jdbcTemplate.update("UPDATE invitations SET status = ? WHERE id = ?", status, invitationId);
		}
		for (String invalidStatus : List.of("CANCELLED", "pending", "")) {
			assertConstraintViolation(() -> this.jdbcTemplate.update("UPDATE invitations SET status = ? WHERE id = ?",
					invalidStatus, invitationId), "invitations_status_check");
		}

		this.jdbcTemplate.update("UPDATE invitations SET role = 'LEADER' WHERE id = ?", invitationId);
		for (String invalidRole : List.of("OWNER", "member", "")) {
			assertConstraintViolation(() -> this.jdbcTemplate.update("UPDATE invitations SET role = ? WHERE id = ?",
					invalidRole, invitationId), "invitations_role_check");
		}
	}

	@Test
	void requiredColumnsRejectNull() {
		for (String column : List.of("group_id", "inviter_id", "invitee_email", "role", "status", "created_at",
				"expires_at")) {
			Long invitationId = insertInvitation(this.groupId, column + "@example.com");
			assertThatThrownBy(() -> this.jdbcTemplate
				.update("UPDATE invitations SET " + column + " = NULL WHERE id = ?", invitationId))
				.as(column)
				.isInstanceOf(DataIntegrityViolationException.class);
		}
	}

	@Test
	void enforcesForeignKeysAndCascadeOnGroupDelete() {
		long missingGroupId = this.groupId + this.otherGroupId + 9999L;
		long missingUserId = this.leaderId + 9999L;

		assertConstraintViolation(() -> insertInvitation(missingGroupId, "member@example.com"),
				"invitations_group_id_fkey");
		assertConstraintViolation(() -> this.jdbcTemplate.update("""
				INSERT INTO invitations (group_id, inviter_id, invitee_email, expires_at)
				VALUES (?, ?, 'member@example.com', NOW() + INTERVAL '7 days')
				""", this.groupId, missingUserId), "invitations_inviter_id_fkey");

		insertInvitation(this.groupId, "member@example.com");
		// Không xóa được người đã gửi lời mời
		assertConstraintViolation(() -> this.jdbcTemplate.update("DELETE FROM users WHERE id = ?", this.leaderId),
				"invitations_inviter_id_fkey");

		// Xóa nhóm thì xóa luôn lời mời của nhóm
		this.jdbcTemplate.update("DELETE FROM work_groups WHERE id = ?", this.groupId);
		Integer remaining = this.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM invitations WHERE group_id = ?",
				Integer.class, this.groupId);
		assertThat(remaining).isZero();
	}

	/** Hạn xác nhận phải sau thời điểm gửi (PA03 mục 4.2.4, #35). */
	@Test
	void expiresAtMustBeAfterCreatedAt() {
		Long invitationId = insertInvitation(this.groupId, "member@example.com");

		assertConstraintViolation(() -> this.jdbcTemplate
			.update("UPDATE invitations SET expires_at = created_at WHERE id = ?", invitationId),
				"invitations_expires_at_check");
		assertConstraintViolation(() -> this.jdbcTemplate.update(
				"UPDATE invitations SET expires_at = created_at - INTERVAL '1 second' WHERE id = ?", invitationId),
				"invitations_expires_at_check");
	}

	/**
	 * Lời mời có trước migration của #35 được gán hạn 7 ngày kể từ lúc gửi, kể cả lời mời vì thế mà đã quá hạn; trạng
	 * thái giữ nguyên. Chạy các migration trong một schema riêng, dừng trước migration của #35, thêm lời mời, rồi chạy
	 * tiếp.
	 */
	@Test
	void migrationGivesExistingInvitationsSevenDaysFromSentAt() {
		String schema = "invitation_backfill_test";
		this.jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
		try {
			Flyway.configure()
				.dataSource(this.dataSource)
				.schemas(schema)
				.target("202612182230")
				.load()
				.migrate();
			Long userId = this.jdbcTemplate.queryForObject("INSERT INTO " + schema
					+ ".users (full_name, email, password_hash) VALUES ('A', 'a@example.com', 'x') RETURNING id",
					Long.class);
			Long groupInSchema = this.jdbcTemplate.queryForObject(
					"INSERT INTO " + schema + ".work_groups (name) VALUES ('G') RETURNING id", Long.class);
			Instant recent = Instant.now().truncatedTo(ChronoUnit.SECONDS).minus(1, ChronoUnit.DAYS);
			Instant old = recent.minus(30, ChronoUnit.DAYS);
			for (Map.Entry<String, Instant> invitation : Map.of("recent@example.com", recent, "old@example.com", old)
				.entrySet()) {
				this.jdbcTemplate.update("INSERT INTO " + schema
						+ ".invitations (group_id, inviter_id, invitee_email, created_at) VALUES (?, ?, ?, ?)",
						groupInSchema, userId, invitation.getKey(), Timestamp.from(invitation.getValue()));
			}

			Flyway.configure().dataSource(this.dataSource).schemas(schema).load().migrate();

			Map<String, Instant> expiresAt = this.jdbcTemplate.query(
					"SELECT invitee_email, expires_at FROM " + schema + ".invitations", (rs) -> {
						Map<String, Instant> result = new HashMap<>();
						while (rs.next()) {
							result.put(rs.getString("invitee_email"), rs.getTimestamp("expires_at").toInstant());
						}
						return result;
					});
			assertThat(expiresAt).containsEntry("recent@example.com", recent.plus(7, ChronoUnit.DAYS))
				.containsEntry("old@example.com", old.plus(7, ChronoUnit.DAYS));
			assertThat(this.jdbcTemplate.queryForList("SELECT status FROM " + schema + ".invitations", String.class))
				.containsOnly("PENDING");
		}
		finally {
			this.jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
		}
	}

	/** Một email có tối đa một lời mời PENDING trong mỗi nhóm; lời mời đã xử lý không chặn việc mời lại. */
	@Test
	void allowsAtMostOnePendingInvitationPerEmailInGroup() {
		Long firstId = insertInvitation(this.groupId, "member@example.com");

		assertConstraintViolation(() -> insertInvitation(this.groupId, "member@example.com"),
				"invitations_group_invitee_pending_key");

		// Cùng email ở nhóm khác, hoặc email khác ở cùng nhóm: hợp lệ
		insertInvitation(this.otherGroupId, "member@example.com");
		insertInvitation(this.groupId, "other@example.com");

		// Lời mời cũ đã từ chối thì gửi được lời mời PENDING mới, và nhiều lời mời đã xử lý cùng tồn tại được
		this.jdbcTemplate.update("UPDATE invitations SET status = 'DECLINED' WHERE id = ?", firstId);
		Long secondId = insertInvitation(this.groupId, "member@example.com");
		this.jdbcTemplate.update("UPDATE invitations SET status = 'ACCEPTED' WHERE id = ?", secondId);
		insertInvitation(this.groupId, "member@example.com");

		Integer count = this.jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM invitations WHERE group_id = ? AND invitee_email = 'member@example.com'",
				Integer.class, this.groupId);
		assertThat(count).isEqualTo(3);
	}

	@Test
	void createsExpectedIndexes() {
		Map<String, String> indexDefinitions = this.jdbcTemplate.query(
				"SELECT indexname, indexdef FROM pg_indexes WHERE schemaname = 'public' AND tablename = 'invitations'",
				(rs) -> {
					Map<String, String> result = new HashMap<>();
					while (rs.next()) {
						result.put(rs.getString("indexname"), rs.getString("indexdef"));
					}
					return result;
				});

		assertThat(indexDefinitions).containsOnlyKeys("invitations_pkey", "invitations_group_invitee_pending_key",
				"invitations_invitee_email_status_idx");
		assertThat(indexDefinitions.get("invitations_group_invitee_pending_key"))
			.startsWith("CREATE UNIQUE INDEX ")
			.contains("(group_id, invitee_email)")
			.contains("WHERE ((status)::text = 'PENDING'::text)");
		assertThat(indexDefinitions.get("invitations_invitee_email_status_idx")).startsWith("CREATE INDEX ")
			.contains("(invitee_email, status)");
	}

	private static void assertConstraintViolation(ThrowingCallable action, String expectedConstraintName) {
		assertThatThrownBy(action).isInstanceOf(DataIntegrityViolationException.class).satisfies(ex -> {
			assertThat(ex.getCause()).isInstanceOf(PSQLException.class);
			PSQLException psql = (PSQLException) ex.getCause();
			assertThat(psql.getServerErrorMessage()).isNotNull();
			assertThat(psql.getServerErrorMessage().getConstraint()).isEqualTo(expectedConstraintName);
		});
	}

	private Long insertUser(String fullName, String email) {
		return this.jdbcTemplate.queryForObject("""
				INSERT INTO users (full_name, email, password_hash)
				VALUES (?, ?, '$2a$10$hash')
				RETURNING id
				""", Long.class, fullName, email);
	}

	private Long insertGroup(String name) {
		return this.jdbcTemplate.queryForObject("INSERT INTO work_groups (name) VALUES (?) RETURNING id", Long.class,
				name);
	}

	private Long insertInvitation(Long targetGroupId, String inviteeEmail) {
		return this.jdbcTemplate.queryForObject("""
				INSERT INTO invitations (group_id, inviter_id, invitee_email, expires_at)
				VALUES (?, ?, ?, NOW() + INTERVAL '7 days')
				RETURNING id
				""", Long.class, targetGroupId, this.leaderId, inviteeEmail);
	}

	private static void assertColumn(Map<String, Object> column, String expectedName, String expectedDataType,
			Integer expectedMaxLength) {
		assertThat(column.get("column_name")).isEqualTo(expectedName);
		assertThat(column.get("data_type")).isEqualTo(expectedDataType);
		assertThat(column.get("character_maximum_length")).isEqualTo(expectedMaxLength);
		assertThat(column.get("is_nullable")).isEqualTo("NO");
	}

}
