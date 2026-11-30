package com.teamwork.backend.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import com.teamwork.backend.TestcontainersConfiguration;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Kiểm tra cấu trúc bảng {@code tasks}, các ràng buộc toàn vẹn và chỉ mục trên PostgreSQL 17
 * cho migration của issue #20.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TaskMigrationTests {

	private static final TimeZone TEST_TIME_ZONE = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");

	private static TimeZone originalTimeZone;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private Flyway flyway;

	private Long groupId;

	private Long leaderId;

	private Long memberId;

	@BeforeAll
	static void useIanaTimeZone() {
		originalTimeZone = TimeZone.getDefault();
		TimeZone.setDefault(TEST_TIME_ZONE);
	}

	@AfterAll
	static void restoreTimeZone() {
		TimeZone.setDefault(originalTimeZone);
	}

	@BeforeEach
	void setUpFixtures() {
		cleanDatabase();
		this.leaderId = insertUser("Nguyễn Minh Tuấn", "leader@example.com");
		this.memberId = insertUser("Phạm Đức An", "member@example.com");
		this.groupId = insertGroup("Đồ án CNPM");
	}

	/** Các lớp test khác dùng chung CSDL và xóa bảng {@code users}; dữ liệu còn lại sẽ chặn việc đó. */
	@AfterEach
	void cleanDatabase() {
		this.jdbcTemplate.update("DELETE FROM tasks");
		this.jdbcTemplate.update("DELETE FROM group_members");
		this.jdbcTemplate.update("DELETE FROM work_groups");
		this.jdbcTemplate.update("DELETE FROM users");
	}

	@Test
	void createsTasksTableWithExpectedColumnsAndDefaults() {
		assertThat(this.flyway.info().pending()).isEmpty();

		List<Map<String, Object>> columns = this.jdbcTemplate.queryForList("""
				SELECT column_name, data_type, character_maximum_length, is_nullable
				FROM information_schema.columns
				WHERE table_schema = 'public' AND table_name = 'tasks'
				ORDER BY ordinal_position
				""");

		assertThat(columns).hasSize(10);
		assertColumn(columns.get(0), "id", "bigint", null, "NO");
		assertColumn(columns.get(1), "group_id", "bigint", null, "NO");
		assertColumn(columns.get(2), "title", "character varying", 255, "NO");
		assertColumn(columns.get(3), "description", "text", null, "YES");
		assertColumn(columns.get(4), "due_date", "date", null, "NO");
		assertColumn(columns.get(5), "status", "character varying", 20, "NO");
		assertColumn(columns.get(6), "assignee_id", "bigint", null, "NO");
		assertColumn(columns.get(7), "creator_id", "bigint", null, "NO");
		assertColumn(columns.get(8), "created_at", "timestamp with time zone", null, "NO");
		assertColumn(columns.get(9), "updated_at", "timestamp with time zone", null, "NO");

		String maxTitle = "a".repeat(255);
		LocalDate dueDate = LocalDate.of(2026, 12, 15);
		Long taskId = this.jdbcTemplate.queryForObject("""
				INSERT INTO tasks (group_id, title, due_date, assignee_id, creator_id)
				VALUES (?, ?, ?, ?, ?)
				RETURNING id
				""", Long.class, this.groupId, maxTitle, Date.valueOf(dueDate), this.memberId, this.leaderId);

		Map<String, Object> saved = this.jdbcTemplate.queryForMap(
				"SELECT title, description, due_date, status, created_at, updated_at FROM tasks WHERE id = ?", taskId);
		assertThat(saved.get("title")).isEqualTo(maxTitle);
		assertThat(saved.get("description")).isNull();
		assertThat(saved.get("due_date")).isEqualTo(Date.valueOf(dueDate));
		assertThat(saved.get("status")).isEqualTo("TODO");
		assertThat(saved.get("created_at")).isNotNull();
		assertThat(saved.get("updated_at")).isNotNull();

		// Tiêu đề vượt quá 255 ký tự bị từ chối
		assertThatThrownBy(() -> this.jdbcTemplate.update("""
				INSERT INTO tasks (group_id, title, due_date, assignee_id, creator_id)
				VALUES (?, ?, ?, ?, ?)
				""", this.groupId, "a".repeat(256), Date.valueOf(dueDate), this.memberId, this.leaderId))
			.isInstanceOf(DataIntegrityViolationException.class);

		// Các cột bắt buộc không nhận NULL
		assertThatThrownBy(() -> this.jdbcTemplate.update("""
				INSERT INTO tasks (group_id, title, due_date, assignee_id, creator_id)
				VALUES (?, NULL, ?, ?, ?)
				""", this.groupId, Date.valueOf(dueDate), this.memberId, this.leaderId))
			.isInstanceOf(DataIntegrityViolationException.class);

		assertThatThrownBy(() -> this.jdbcTemplate.update("""
				INSERT INTO tasks (group_id, title, due_date, assignee_id, creator_id)
				VALUES (?, ?, NULL, ?, ?)
				""", this.groupId, "Nhiệm vụ", this.memberId, this.leaderId))
			.isInstanceOf(DataIntegrityViolationException.class);

		// status = NULL bị từ chối bởi ràng buộc NOT NULL
		assertThatThrownBy(() -> this.jdbcTemplate.update("""
				INSERT INTO tasks (group_id, title, due_date, status, assignee_id, creator_id)
				VALUES (?, ?, ?, NULL, ?, ?)
				""", this.groupId, "Nhiệm vụ", Date.valueOf(dueDate), this.memberId, this.leaderId))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void enforcesTitleNotBlankAndAllowsLongDescription() {
		LocalDate dueDate = LocalDate.of(2026, 12, 15);
		for (String blankTitle : List.of("", "   ")) {
			assertConstraintViolation(
					() -> insertTask(this.groupId, blankTitle, null, dueDate, this.memberId, this.leaderId),
					"tasks_title_not_blank_check");
		}

		String longDescription = "mô tả ".repeat(80);
		Long taskId = insertTask(this.groupId, "Mô tả dài hơn 255 ký tự", longDescription, dueDate, this.memberId,
				this.leaderId);
		String storedDescription = this.jdbcTemplate.queryForObject("SELECT description FROM tasks WHERE id = ?",
				String.class, taskId);
		assertThat(storedDescription).isEqualTo(longDescription);
	}

	@Test
	void enforcesStatusCheckConstraint() {
		LocalDate dueDate = LocalDate.of(2026, 12, 15);
		Long taskId = insertTask(this.groupId, "Kiểm tra trạng thái", "Mô tả", dueDate, this.memberId, this.leaderId);

		for (String validStatus : List.of("IN_PROGRESS", "DONE", "TODO")) {
			this.jdbcTemplate.update("UPDATE tasks SET status = ? WHERE id = ?", validStatus, taskId);
			String actual = this.jdbcTemplate.queryForObject("SELECT status FROM tasks WHERE id = ?", String.class,
					taskId);
			assertThat(actual).isEqualTo(validStatus);
		}

		for (String invalidStatus : List.of("CANCELLED", "todo", "")) {
			assertConstraintViolation(
					() -> this.jdbcTemplate.update("UPDATE tasks SET status = ? WHERE id = ?", invalidStatus, taskId),
					"tasks_status_check");
		}
	}

	@Test
	void enforcesForeignKeyConstraints() {
		LocalDate dueDate = LocalDate.of(2026, 12, 15);
		long missingGroupId = this.groupId + 9999L;
		long missingUserId = this.leaderId + this.memberId + 9999L;

		// group_id không tồn tại trong work_groups bị từ chối
		assertConstraintViolation(
				() -> insertTask(missingGroupId, "Nhiệm vụ", null, dueDate, this.memberId, this.leaderId),
				"tasks_group_id_fkey");

		// assignee_id không tồn tại trong users bị từ chối
		assertConstraintViolation(
				() -> insertTask(this.groupId, "Nhiệm vụ", null, dueDate, missingUserId, this.leaderId),
				"tasks_assignee_id_fkey");

		// creator_id không tồn tại trong users bị từ chối
		assertConstraintViolation(
				() -> insertTask(this.groupId, "Nhiệm vụ", null, dueDate, this.memberId, missingUserId),
				"tasks_creator_id_fkey");

		Long taskId = insertTask(this.groupId, "Thiết kế CSDL", "Tạo bảng tasks", dueDate, this.memberId,
				this.leaderId);
		assertThat(taskId).isNotNull();

		// Chặn xóa người dùng đang được tham chiếu bởi assignee_id hoặc creator_id
		assertConstraintViolation(() -> this.jdbcTemplate.update("DELETE FROM users WHERE id = ?", this.memberId),
				"tasks_assignee_id_fkey");
		assertConstraintViolation(() -> this.jdbcTemplate.update("DELETE FROM users WHERE id = ?", this.leaderId),
				"tasks_creator_id_fkey");

		// Xóa nhóm trong work_groups tự động xóa các nhiệm vụ thuộc nhóm (ON DELETE CASCADE)
		this.jdbcTemplate.update("DELETE FROM work_groups WHERE id = ?", this.groupId);
		Integer remainingTasks = this.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM tasks WHERE group_id = ?",
				Integer.class, this.groupId);
		assertThat(remainingTasks).isZero();
	}

	@Test
	void createsExpectedNonUniqueIndexes() {
		Map<String, String> indexDefinitions = this.jdbcTemplate.query(
				"SELECT indexname, indexdef FROM pg_indexes WHERE schemaname = 'public' AND tablename = 'tasks'",
				(rs) -> {
					Map<String, String> result = new HashMap<>();
					while (rs.next()) {
						result.put(rs.getString("indexname"), rs.getString("indexdef"));
					}
					return result;
				});

		assertThat(indexDefinitions).containsOnlyKeys("tasks_pkey", "tasks_group_id_status_idx",
				"tasks_assignee_id_idx");
		assertThat(indexDefinitions.get("tasks_group_id_status_idx"))
			.startsWith("CREATE INDEX ")
			.contains("(group_id, status)");
		assertThat(indexDefinitions.get("tasks_assignee_id_idx"))
			.startsWith("CREATE INDEX ")
			.contains("(assignee_id)");

		// Nhiều nhiệm vụ cùng (group_id, status, assignee_id) đều hợp lệ (index không phải UNIQUE)
		LocalDate dueDate = LocalDate.of(2026, 12, 15);
		insertTask(this.groupId, "Nhiệm vụ 1", null, dueDate, this.memberId, this.leaderId);
		insertTask(this.groupId, "Nhiệm vụ 2", null, dueDate, this.memberId, this.leaderId);
		Integer count = this.jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM tasks WHERE group_id = ? AND status = 'TODO' AND assignee_id = ?", Integer.class,
				this.groupId, this.memberId);
		assertThat(count).isEqualTo(2);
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
		return this.jdbcTemplate.queryForObject("""
				INSERT INTO work_groups (name)
				VALUES (?)
				RETURNING id
				""", Long.class, name);
	}

	private Long insertTask(Long targetGroupId, String title, String description, LocalDate dueDate, Long assigneeId,
			Long creatorId) {
		return this.jdbcTemplate.queryForObject("""
				INSERT INTO tasks (group_id, title, description, due_date, assignee_id, creator_id)
				VALUES (?, ?, ?, ?, ?, ?)
				RETURNING id
				""", Long.class, targetGroupId, title, description, Date.valueOf(dueDate), assigneeId, creatorId);
	}

	private static void assertColumn(Map<String, Object> column, String expectedName, String expectedDataType,
			Integer expectedMaxLength, String expectedNullable) {
		assertThat(column.get("column_name")).isEqualTo(expectedName);
		assertThat(column.get("data_type")).isEqualTo(expectedDataType);
		assertThat(column.get("character_maximum_length")).isEqualTo(expectedMaxLength);
		assertThat(column.get("is_nullable")).isEqualTo(expectedNullable);
	}

}
