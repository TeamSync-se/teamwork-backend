package com.teamwork.backend.thread;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
 * Kiểm tra cấu trúc bảng {@code thread_messages}, ràng buộc toàn vẹn và chỉ mục trên PostgreSQL cho issue #24.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ThreadMigrationTests {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private Flyway flyway;

	private Long groupId;
	private Long senderId;

	@BeforeEach
	void setUpFixtures() {
		cleanDatabase();
		this.senderId = this.jdbcTemplate.queryForObject("""
				INSERT INTO users (full_name, email, password_hash)
				VALUES ('Nguyễn Minh Tuấn', 'thread-mig@example.com', '$2a$10$hash')
				RETURNING id
				""", Long.class);
		this.groupId = this.jdbcTemplate.queryForObject("""
				INSERT INTO work_groups (name)
				VALUES ('Nhóm test migration #24')
				RETURNING id
				""", Long.class);
	}

	@AfterEach
	void cleanDatabase() {
		this.jdbcTemplate.update("DELETE FROM thread_messages");
		this.jdbcTemplate.update("DELETE FROM group_members");
		this.jdbcTemplate.update("DELETE FROM work_groups");
		this.jdbcTemplate.update("DELETE FROM users");
	}

	@Test
	void createsThreadMessagesTableWithColumnsCheckAndIndex() {
		assertThat(this.flyway.info().pending()).isEmpty();

		List<Map<String, Object>> columns = this.jdbcTemplate.queryForList("""
				SELECT column_name, data_type, is_nullable
				FROM information_schema.columns
				WHERE table_schema = 'public' AND table_name = 'thread_messages'
				ORDER BY ordinal_position
				""");

		assertThat(columns).hasSize(7);
		assertColumn(columns.get(0), "id", "bigint", "NO");
		assertColumn(columns.get(1), "group_id", "bigint", "NO");
		assertColumn(columns.get(2), "target_type", "character varying", "NO");
		assertColumn(columns.get(3), "target_id", "bigint", "NO");
		assertColumn(columns.get(4), "sender_id", "bigint", "NO");
		assertColumn(columns.get(5), "content", "text", "NO");
		assertColumn(columns.get(6), "created_at", "timestamp with time zone", "NO");

		Map<String, String> indexes = this.jdbcTemplate.query("""
				SELECT indexname, indexdef
				FROM pg_indexes
				WHERE schemaname = 'public' AND tablename = 'thread_messages'
				""", rs -> {
			Map<String, String> result = new HashMap<>();
			while (rs.next()) {
				result.put(rs.getString("indexname"), rs.getString("indexdef"));
			}
			return result;
		});

		assertThat(indexes.values()).anyMatch(
				def -> def.contains("(group_id, target_type, target_id, created_at, id)"));
	}

	@Test
	void enforcesTargetTypeAndContentChecksForeignKeysAndGroupCascade() {
		this.jdbcTemplate.update("""
				INSERT INTO thread_messages (group_id, target_type, target_id, sender_id, content)
				VALUES (?, 'RESOURCE', 10, ?, 'Phản hồi tài nguyên')
				""", this.groupId, this.senderId);
		this.jdbcTemplate.update("""
				INSERT INTO thread_messages (group_id, target_type, target_id, sender_id, content)
				VALUES (?, 'TASK', 10, ?, 'Phản hồi nhiệm vụ')
				""", this.groupId, this.senderId);

		assertCheckViolation(() -> this.jdbcTemplate.update("""
				INSERT INTO thread_messages (group_id, target_type, target_id, sender_id, content)
				VALUES (?, 'MESSAGE', 10, ?, 'Sai loại')
				""", this.groupId, this.senderId));

		assertCheckViolation(() -> this.jdbcTemplate.update("""
				INSERT INTO thread_messages (group_id, target_type, target_id, sender_id, content)
				VALUES (?, 'resource', 10, ?, 'Sai chữ hoa')
				""", this.groupId, this.senderId));

		assertCheckViolation(() -> this.jdbcTemplate.update("""
				INSERT INTO thread_messages (group_id, target_type, target_id, sender_id, content)
				VALUES (?, 'RESOURCE', 10, ?, '   ')
				""", this.groupId, this.senderId));

		assertCheckViolation(() -> this.jdbcTemplate.update("""
				INSERT INTO thread_messages (group_id, target_type, target_id, sender_id, content)
				VALUES (?, 'TASK', 10, ?, '')
				""", this.groupId, this.senderId));

		assertForeignKeyViolation(() -> this.jdbcTemplate.update("""
				INSERT INTO thread_messages (group_id, target_type, target_id, sender_id, content)
				VALUES (?, 'TASK', 10, 999999999, 'Sender không tồn tại')
				""", this.groupId));

		this.jdbcTemplate.update("DELETE FROM work_groups WHERE id = ?", this.groupId);
		Integer remaining = this.jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM thread_messages WHERE group_id = ?", Integer.class, this.groupId);
		assertThat(remaining).isZero();
	}

	private static void assertColumn(Map<String, Object> column, String expectedName, String expectedType,
			String expectedNullable) {
		assertThat(column.get("column_name")).isEqualTo(expectedName);
		assertThat(column.get("data_type")).isEqualTo(expectedType);
		assertThat(column.get("is_nullable")).isEqualTo(expectedNullable);
	}

	private static void assertCheckViolation(ThrowingCallable action) {
		assertSqlState(action, "23514");
	}

	private static void assertForeignKeyViolation(ThrowingCallable action) {
		assertSqlState(action, "23503");
	}

	private static void assertSqlState(ThrowingCallable action, String expectedState) {
		assertThatThrownBy(action).isInstanceOf(DataIntegrityViolationException.class)
			.hasRootCauseInstanceOf(PSQLException.class)
			.satisfies(ex -> {
				Throwable root = ex;
				while (root.getCause() != null) {
					root = root.getCause();
				}
				assertThat(((PSQLException) root).getSQLState()).isEqualTo(expectedState);
			});
	}

}
