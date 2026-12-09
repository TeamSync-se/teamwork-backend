package com.teamwork.backend.message;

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
 * Kiểm tra cấu trúc bảng {@code messages}, ràng buộc toàn vẹn và chỉ mục trên PostgreSQL cho issue #16.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MessageMigrationTests {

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
				VALUES ('Nguyễn Minh Tuấn', 'msg-mig@example.com', '$2a$10$hash')
				RETURNING id
				""", Long.class);
		this.groupId = this.jdbcTemplate.queryForObject("""
				INSERT INTO work_groups (name)
				VALUES ('Nhóm test migration #16')
				RETURNING id
				""", Long.class);
	}

	@AfterEach
	void cleanDatabase() {
		this.jdbcTemplate.update("DELETE FROM messages");
		this.jdbcTemplate.update("DELETE FROM group_members");
		this.jdbcTemplate.update("DELETE FROM work_groups");
		this.jdbcTemplate.update("DELETE FROM users");
	}

	@Test
	void createsMessagesTableWithColumnsCheckAndIndex() {
		assertThat(this.flyway.info().pending()).isEmpty();

		List<Map<String, Object>> columns = this.jdbcTemplate.queryForList("""
				SELECT column_name, data_type, is_nullable
				FROM information_schema.columns
				WHERE table_schema = 'public' AND table_name = 'messages'
				ORDER BY ordinal_position
				""");

		assertThat(columns).hasSize(5);
		assertColumn(columns.get(0), "id", "bigint", "NO");
		assertColumn(columns.get(1), "group_id", "bigint", "NO");
		assertColumn(columns.get(2), "sender_id", "bigint", "NO");
		assertColumn(columns.get(3), "content", "text", "NO");
		assertColumn(columns.get(4), "created_at", "timestamp with time zone", "NO");

		Map<String, String> indexes = this.jdbcTemplate.query(
				"SELECT indexname, indexdef FROM pg_indexes WHERE schemaname = 'public' AND tablename = 'messages'",
				rs -> {
					Map<String, String> result = new HashMap<>();
					while (rs.next()) {
						result.put(rs.getString("indexname"), rs.getString("indexdef"));
					}
					return result;
				});

		assertThat(indexes).containsOnlyKeys("messages_pkey", "idx_messages_group_created");
		assertThat(indexes.get("idx_messages_group_created"))
			.startsWith("CREATE INDEX ")
			.contains("(group_id, created_at, id)");
	}

	@Test
	void rejectsBlankContentWithCheckConstraint() {
		for (String blank : List.of("", "   ")) {
			assertConstraintViolation(
					() -> this.jdbcTemplate.update(
							"INSERT INTO messages (group_id, sender_id, content) VALUES (?, ?, ?)",
							this.groupId, this.senderId, blank),
					"messages_content_check");
		}
	}

	@Test
	void cascadesDeleteWhenGroupIsDeleted() {
		Long messageId = this.jdbcTemplate.queryForObject("""
				INSERT INTO messages (group_id, sender_id, content)
				VALUES (?, ?, 'Tin nhắn sẽ bị xóa theo nhóm')
				RETURNING id
				""", Long.class, this.groupId, this.senderId);
		assertThat(messageId).isNotNull();

		this.jdbcTemplate.update("DELETE FROM work_groups WHERE id = ?", this.groupId);

		Integer remaining = this.jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM messages WHERE group_id = ?", Integer.class, this.groupId);
		assertThat(remaining).isZero();
	}

	private static void assertConstraintViolation(ThrowingCallable action, String expectedConstraintName) {
		assertThatThrownBy(action).isInstanceOf(DataIntegrityViolationException.class).satisfies(ex -> {
			assertThat(ex.getCause()).isInstanceOf(PSQLException.class);
			PSQLException psql = (PSQLException) ex.getCause();
			assertThat(psql.getServerErrorMessage()).isNotNull();
			assertThat(psql.getServerErrorMessage().getConstraint()).isEqualTo(expectedConstraintName);
		});
	}

	private static void assertColumn(Map<String, Object> column, String expectedName, String expectedDataType,
			String expectedNullable) {
		assertThat(column.get("column_name")).isEqualTo(expectedName);
		assertThat(column.get("data_type")).isEqualTo(expectedDataType);
		assertThat(column.get("is_nullable")).isEqualTo(expectedNullable);
	}

}
