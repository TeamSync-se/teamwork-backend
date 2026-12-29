package com.teamwork.backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Kiểm thử đầu-cuối cho scripts/backup-db.sh và scripts/restore-db.sh chạy trực tiếp bên trong
 * container PostgreSQL 17 (Testcontainers) để đảm bảo chạy nhất quán trên cả Windows và CI Linux.
 */
@Testcontainers
class DatabaseBackupRestoreTests {

	private static final Path BACKUP_SCRIPT_HOST = Path.of("scripts", "backup-db.sh");

	private static final Path RESTORE_SCRIPT_HOST = Path.of("scripts", "restore-db.sh");

	private static final String BACKUP_SCRIPT_CONTAINER = "/tmp/scripts/backup-db.sh";

	private static final String RESTORE_SCRIPT_CONTAINER = "/tmp/scripts/restore-db.sh";

	private static final String SOURCE_DB = "teamwork_backup_source";

	private static final String BASELINE_DIR = "/tmp/baseline-backups";

	private static final List<String> BUSINESS_TABLES = List.of(
			"users",
			"work_groups",
			"group_members",
			"invitations",
			"messages",
			"resources",
			"thread_messages",
			"tasks",
			"notifications",
			"meetings",
			"meeting_time_slots",
			"meeting_participants",
			"meeting_votes");

	@Container
	private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:17"));

	private static String baselineDumpPath;

	private static List<String> baselineFlywayVersions;

	private static long sampleConfirmedMeetingId;

	private static long sampleConfirmedSlotId;

	private static long sampleMaxUserId;

	@BeforeAll
	static void setUpContainerAndBaselineBackup() throws Exception {
		POSTGRES.copyFileToContainer(
				MountableFile.forHostPath(BACKUP_SCRIPT_HOST.toAbsolutePath(), 0755),
				BACKUP_SCRIPT_CONTAINER);
		POSTGRES.copyFileToContainer(
				MountableFile.forHostPath(RESTORE_SCRIPT_HOST.toAbsolutePath(), 0755),
				RESTORE_SCRIPT_CONTAINER);

		// Xác thực bằng ~/.pgpass (quyền 0600) để không truyền mật khẩu qua đối số dòng lệnh.
		String pgpassLine = String.format("127.0.0.1:5432:*:%s:%s", POSTGRES.getUsername(), POSTGRES.getPassword());
		ExecResult pgpassRes = POSTGRES.execInContainer(
				"bash",
				"-euo",
				"pipefail",
				"-c",
				"printf '%s\\n' \"$1\" > /root/.pgpass && chmod 0600 /root/.pgpass && mkdir -p \"$2\"",
				"bash",
				pgpassLine,
				BASELINE_DIR);
		assertThat(pgpassRes.getExitCode()).as("Tạo ~/.pgpass lỗi: %s", pgpassRes.getStderr()).isZero();

		createDatabase(SOURCE_DB);
		Flyway flyway = migrateDatabase(SOURCE_DB);
		baselineFlywayVersions = Arrays.stream(flyway.info().applied())
			.map((info) -> info.getVersion().getVersion())
			.toList();
		assertThat(baselineFlywayVersions).isNotEmpty();
		assertThat(flyway.info().pending()).isEmpty();

		insertSampleData(SOURCE_DB);

		ExecResult backupRes = runScript(
				BACKUP_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", SOURCE_DB, "BACKUP_DIR", BASELINE_DIR));
		assertThat(backupRes.getExitCode())
			.as("Sao lưu baseline lỗi.\nstdout: %s\nstderr: %s", backupRes.getStdout(), backupRes.getStderr())
			.isZero();

		baselineDumpPath = findSingleDumpFile(BASELINE_DIR);
	}

	@Test
	void scriptsUseLfLineEndings() throws Exception {
		for (Path script : List.of(BACKUP_SCRIPT_HOST, RESTORE_SCRIPT_HOST)) {
			byte[] content = Files.readAllBytes(script);
			assertThat(content).as("%s không được chứa byte CR (\\r)", script).doesNotContain((byte) '\r');
		}
	}

	@Test
	void backupCreatesDumpAndChecksumAndEnforcesRetentionPolicy() throws Exception {
		String dir = "/tmp/retention-backups";
		String preMigrationDir = dir + "/pre-migration";
		String expiredDump = dir + "/old_expired_20260101T000000Z.dump";
		String expiredSha = expiredDump + ".sha256";
		String freshDump = dir + "/recent_keep_20260109T000000Z.dump";
		String freshSha = freshDump + ".sha256";
		String preMigrationDump = preMigrationDir + "/before_v99_20260101T000000Z.dump";

		ExecResult prep = POSTGRES.execInContainer(
				"bash",
				"-euo",
				"pipefail",
				"-c",
				"mkdir -p \"$1\" && touch \"$2\" \"$3\" \"$4\" \"$5\" \"$6\" "
						+ "&& touch -d '10 days ago' \"$2\" \"$3\" \"$6\" "
						+ "&& touch -d '2 days ago' \"$4\" \"$5\"",
				"bash",
				preMigrationDir,
				expiredDump,
				expiredSha,
				freshDump,
				freshSha,
				preMigrationDump);
		assertThat(prep.getExitCode()).as(prep.getStderr()).isZero();

		// Các giá trị BACKUP_RETENTION_DAYS không hợp lệ phải báo lỗi và không xóa tệp nào.
		for (String invalidValue : List.of("0", "-3", "abc", "")) {
			ExecResult invalidRes = runScript(
					BACKUP_SCRIPT_CONTAINER,
					Map.of("PGDATABASE", SOURCE_DB, "BACKUP_DIR", dir, "BACKUP_RETENTION_DAYS", invalidValue));
			assertThat(invalidRes.getExitCode())
				.as("BACKUP_RETENTION_DAYS='%s' phải thoát khác 0", invalidValue)
				.isNotZero();
			assertThat(invalidRes.getStderr()).contains("BACKUP_RETENTION_DAYS");
			assertThat(fileExists(expiredDump)).isTrue();
			assertThat(fileExists(expiredSha)).isTrue();
			assertThat(fileExists(freshDump)).isTrue();
		}

		// Chạy sao lưu hợp lệ với BACKUP_RETENTION_DAYS=7.
		ExecResult backupRes = runScript(
				BACKUP_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", SOURCE_DB, "BACKUP_DIR", dir, "BACKUP_RETENTION_DAYS", "7"));
		assertThat(backupRes.getExitCode())
			.as("stdout: %s\nstderr: %s", backupRes.getStdout(), backupRes.getStderr())
			.isZero();

		assertThat(fileExists(expiredDump)).as("Bản quá hạn .dump phải bị xóa").isFalse();
		assertThat(fileExists(expiredSha)).as("Bản quá hạn .sha256 phải bị xóa").isFalse();
		assertThat(fileExists(freshDump)).as("Bản còn hạn .dump phải được giữ").isTrue();
		assertThat(fileExists(freshSha)).as("Bản còn hạn .sha256 phải được giữ").isTrue();
		assertThat(fileExists(preMigrationDump)).as("Bản trong thư mục con pre-migration không bị xóa").isTrue();

		// Xác nhận bản mới sinh đủ cặp .dump + .sha256 quyền 0600, khớp checksum và có flyway_schema_history.
		ExecResult findNew = POSTGRES.execInContainer(
				"bash",
				"-euo",
				"pipefail",
				"-c",
				"find \"$1\" -maxdepth 1 -type f -name '*.dump' ! -name 'recent_keep_*' -print",
				"bash",
				dir);
		assertThat(findNew.getExitCode()).isZero();
		String newDump = findNew.getStdout().trim();
		assertThat(newDump).isNotBlank();
		String newSha = newDump + ".sha256";

		assertThat(fileMode(newDump)).isEqualTo("600");
		assertThat(fileMode(newSha)).isEqualTo("600");

		ExecResult verifyChecksum = POSTGRES.execInContainer(
				"bash", "-euo", "pipefail", "-c", "cd \"$1\" && sha256sum -c \"$(basename -- \"$2\")\"", "bash", dir,
				newSha);
		assertThat(verifyChecksum.getExitCode()).as(verifyChecksum.getStderr()).isZero();

		ExecResult listRes = POSTGRES.execInContainer("pg_restore", "--list", newDump);
		assertThat(listRes.getExitCode()).isZero();
		assertThat(listRes.getStdout()).contains("TABLE public flyway_schema_history");
	}

	@Test
	void backupCleansUpPartialFilesWhenVerificationFails() throws Exception {
		String emptyDb = "teamwork_backup_empty_no_flyway";
		createDatabase(emptyDb);
		String dir = "/tmp/failed-backups";
		POSTGRES.execInContainer("rm", "-rf", dir);

		// DB trống không có bảng public.flyway_schema_history -> bước tự kiểm TOC phải thất bại và dọn sạch tệp tạm.
		ExecResult noFlywayRes = runScript(
				BACKUP_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", emptyDb, "BACKUP_DIR", dir));
		assertThat(noFlywayRes.getExitCode()).isNotZero();
		assertThat(noFlywayRes.getStderr()).contains("flyway_schema_history");
		assertDirectoryIsEmpty(dir);

		// DB không tồn tại -> pg_dump thất bại và không được để lại tệp .dump/.sha256/.tmp nào.
		ExecResult missingDbRes = runScript(
				BACKUP_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", "db_khong_ton_tai_43", "BACKUP_DIR", dir));
		assertThat(missingDbRes.getExitCode()).isNotZero();
		assertDirectoryIsEmpty(dir);
	}

	@Test
	void restoreIntoEmptyDatabaseRestoresDataCyclicForeignKeyAndFlywayHistory() throws Exception {
		String targetDb = "teamwork_restore_empty";
		createDatabase(targetDb);

		ExecResult restoreRes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				baselineDumpPath);
		assertThat(restoreRes.getExitCode())
			.as("stdout: %s\nstderr: %s", restoreRes.getStdout(), restoreRes.getStderr())
			.isZero();

		assertRestoredDatabaseMatchesBaseline(targetDb);

		// Kiểm tra khóa ngoại kép vòng DEFERRABLE INITIALLY DEFERRED được giữ nguyên.
		try (Connection conn = openConnection(targetDb);
				PreparedStatement ps = conn.prepareStatement(
						"SELECT condeferrable, condeferred FROM pg_constraint WHERE conname = 'fk_meetings_confirmed_slot'");
				ResultSet rs = ps.executeQuery()) {
			assertThat(rs.next()).isTrue();
			assertThat(rs.getBoolean("condeferrable")).isTrue();
			assertThat(rs.getBoolean("condeferred")).isTrue();
		}

		// Kiểm tra sequence được đồng bộ để chèn bản ghi mới không trùng PK.
		try (Connection conn = openConnection(targetDb);
				PreparedStatement ps = conn.prepareStatement(
						"INSERT INTO users (full_name, email, password_hash) VALUES (?, ?, ?) RETURNING id")) {
			ps.setString(1, "Người dùng mới");
			ps.setString(2, "after-restore@example.com");
			ps.setString(3, "$2a$10$afterrestorehash");
			try (ResultSet rs = ps.executeQuery()) {
				assertThat(rs.next()).isTrue();
				assertThat(rs.getLong(1)).isGreaterThan(sampleMaxUserId);
			}
		}
	}

	@Test
	void restoreIntoDirtyDatabaseRemovesExtraTableAndRevertsFlywayHistory() throws Exception {
		String targetDb = "teamwork_restore_dirty";
		createDatabase(targetDb);
		migrateDatabase(targetDb);
		insertSampleData(targetDb);

		// Giả lập trạng thái sau mốc sao lưu: sửa/xóa dữ liệu, thêm bảng có FK tới users và thêm dòng migration mới.
		try (Connection conn = openConnection(targetDb); Statement stmt = conn.createStatement()) {
			stmt.executeUpdate("UPDATE work_groups SET name = 'Tên đã bị sửa sau sao lưu'");
			stmt.executeUpdate("DELETE FROM messages");
			stmt.executeUpdate("""
					CREATE TABLE post_backup_audit (
					    id BIGSERIAL PRIMARY KEY,
					    user_id BIGINT NOT NULL REFERENCES users(id),
					    note TEXT NOT NULL
					)
					""");
			stmt.executeUpdate(
					"INSERT INTO post_backup_audit (user_id, note) VALUES ((SELECT id FROM users ORDER BY id LIMIT 1), 'dữ liệu phát sinh')");
			stmt.executeUpdate("""
					INSERT INTO flyway_schema_history
					    (installed_rank, version, description, type, script, checksum, installed_by, execution_time, success)
					VALUES
					    ((SELECT COALESCE(MAX(installed_rank), 0) + 1 FROM flyway_schema_history),
					     '209901010000', 'fake future migration', 'SQL', 'V209901010000__fake.sql', 12345, 'test', 1, true)
					""");
		}

		ExecResult restoreRes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				baselineDumpPath);
		assertThat(restoreRes.getExitCode())
			.as("stdout: %s\nstderr: %s", restoreRes.getStdout(), restoreRes.getStderr())
			.isZero();

		assertThat(tableExists(targetDb, "post_backup_audit"))
			.as("Bảng phát sinh sau mốc sao lưu phải bị xóa sạch")
			.isFalse();
		assertRestoredDatabaseMatchesBaseline(targetDb);
	}

	@Test
	void restoreRejectsMissingYesChecksumMismatchCorruptDumpAndRollsBackOnMidTransactionError() throws Exception {
		String targetDb = "teamwork_restore_guard";
		createDatabase(targetDb);
		try (Connection conn = openConnection(targetDb); Statement stmt = conn.createStatement()) {
			stmt.executeUpdate("CREATE TABLE sentinel_guard (id INT PRIMARY KEY, marker TEXT NOT NULL)");
			stmt.executeUpdate("INSERT INTO sentinel_guard (id, marker) VALUES (1, 'nguyen-ven')");
		}

		// 1. Thiếu cờ --yes.
		ExecResult missingYes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				baselineDumpPath);
		assertThat(missingYes.getExitCode()).isNotZero();
		assertSentinelUnchanged(targetDb);

		// 1b. Tệp không tồn tại.
		ExecResult missingFile = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				"/tmp/khong-ton-tai-43.dump");
		assertThat(missingFile.getExitCode()).isNotZero();
		assertSentinelUnchanged(targetDb);

		// 1c. Tệp rỗng 0 byte.
		String emptyDump = "/tmp/empty-43.dump";
		ExecResult prepEmpty = POSTGRES.execInContainer("bash", "-euo", "pipefail", "-c", ": > \"$1\"", "bash",
				emptyDump);
		assertThat(prepEmpty.getExitCode()).isZero();
		ExecResult emptyRes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				emptyDump);
		assertThat(emptyRes.getExitCode()).isNotZero();
		assertSentinelUnchanged(targetDb);

		// 2. Tệp .sha256 bị lệch.
		String badShaDir = "/tmp/bad-sha";
		String badShaDump = badShaDir + "/copy.dump";
		String badShaFile = badShaDump + ".sha256";
		ExecResult prepBadSha = POSTGRES.execInContainer(
				"bash",
				"-euo",
				"pipefail",
				"-c",
				"mkdir -p \"$1\" && cp \"$2\" \"$3\" && printf '%064d  copy.dump\\n' 0 > \"$4\"",
				"bash",
				badShaDir,
				baselineDumpPath,
				badShaDump,
				badShaFile);
		assertThat(prepBadSha.getExitCode()).isZero();

		ExecResult mismatchRes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				badShaDump);
		assertThat(mismatchRes.getExitCode()).isNotZero();
		assertSentinelUnchanged(targetDb);

		// 3. Tệp hỏng không phải custom dump hợp lệ.
		String corruptDump = "/tmp/corrupt-header.dump";
		POSTGRES.execInContainer("bash", "-c", "printf 'not-a-valid-pg-dump' > \"$1\"", "bash", corruptDump);
		ExecResult corruptRes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				corruptDump);
		assertThat(corruptRes.getExitCode()).isNotZero();
		assertSentinelUnchanged(targetDb);

		// 4. Lỗi giữa chừng sau khi pg_restore --list đã qua (cắt phần thân dữ liệu cuối tệp dump).
		// Nếu giao dịch không rollback thì sentinel_guard sẽ biến mất do DROP SCHEMA public CASCADE.
		String truncatedDump = "/tmp/truncated-body.dump";
		ExecResult truncateRes = POSTGRES.execInContainer(
				"bash",
				"-euo",
				"pipefail",
				"-c",
				"cp \"$1\" \"$2\" && sz=$(stat -c%s \"$2\") && truncate -s $((sz - 64)) \"$2\"",
				"bash",
				baselineDumpPath,
				truncatedDump);
		assertThat(truncateRes.getExitCode()).as(truncateRes.getStderr()).isZero();

		ExecResult preList = POSTGRES.execInContainer("pg_restore", "--list", truncatedDump);
		assertThat(preList.getExitCode())
			.as("Kịch bản test cần tệp cắt phần thân vẫn đọc được TOC bằng pg_restore --list")
			.isZero();

		ExecResult preHistoryExtract = POSTGRES.execInContainer(
				"pg_restore",
				"--data-only",
				"--schema=public",
				"--table=flyway_schema_history",
				"-f",
				"/dev/null",
				truncatedDump);
		assertThat(preHistoryExtract.getExitCode())
			.as("Kịch bản test cần tệp cắt phần thân vẫn qua bước kiểm manifest flyway_schema_history trước giao dịch")
			.isZero();

		ExecResult midErrorRes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				truncatedDump);
		assertThat(midErrorRes.getExitCode()).isNotZero();
		assertSentinelUnchanged(targetDb);
	}

	@Test
	void restoreRejectsOutOfScopeAndIncompleteArchivesWithoutModifyingTarget() throws Exception {
		String targetDb = "teamwork_restore_scope_guard";
		createDatabase(targetDb);
		try (Connection conn = openConnection(targetDb); Statement stmt = conn.createStatement()) {
			stmt.executeUpdate("CREATE TABLE sentinel_guard (id INT PRIMARY KEY, marker TEXT NOT NULL)");
			stmt.executeUpdate("INSERT INTO sentinel_guard (id, marker) VALUES (1, 'nguyen-ven')");
		}

		String workDir = "/tmp/wrong-archives";
		POSTGRES.execInContainer("rm", "-rf", workDir);
		POSTGRES.execInContainer("mkdir", "-p", workDir);

		// 1. Archive hợp lệ của schema khác (có checksum khớp).
		String otherSchemaDb = "wrong_other_schema_db";
		createDatabase(otherSchemaDb);
		try (Connection conn = openConnection(otherSchemaDb); Statement stmt = conn.createStatement()) {
			stmt.executeUpdate("CREATE SCHEMA other_app");
			stmt.executeUpdate("CREATE TABLE other_app.notes (id INT PRIMARY KEY, body TEXT NOT NULL)");
			stmt.executeUpdate("INSERT INTO other_app.notes (id, body) VALUES (1, 'khong-phai-teamsync')");
		}
		String otherSchemaDump = workDir + "/other_schema.dump";
		createDumpWithChecksum(otherSchemaDump, "--format=custom", "--schema=other_app", otherSchemaDb);
		ExecResult otherSchemaRes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				otherSchemaDump);
		assertThat(otherSchemaRes.getExitCode()).as("Archive schema khác phải bị từ chối").isNotZero();
		assertThat(otherSchemaRes.getStderr()).contains("public.flyway_schema_history");
		assertSentinelUnchanged(targetDb);

		// 2. Archive schema public của ứng dụng khác không có Flyway (có checksum khớp).
		String noFlywayDb = "wrong_no_flyway_db";
		createDatabase(noFlywayDb);
		try (Connection conn = openConnection(noFlywayDb); Statement stmt = conn.createStatement()) {
			stmt.executeUpdate("CREATE TABLE unrelated_items (id INT PRIMARY KEY, label TEXT NOT NULL)");
			stmt.executeUpdate("INSERT INTO unrelated_items (id, label) VALUES (1, 'other-app')");
		}
		String noFlywayDump = workDir + "/no_flyway.dump";
		createDumpWithChecksum(noFlywayDump, "--format=custom", "--schema=public", noFlywayDb);
		ExecResult noFlywayRes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				noFlywayDump);
		assertThat(noFlywayRes.getExitCode()).as("Archive thiếu Flyway phải bị từ chối").isNotZero();
		assertThat(noFlywayRes.getStderr()).contains("public.flyway_schema_history");
		assertSentinelUnchanged(targetDb);

		// 3. Archive --schema-only của chính SOURCE_DB (có bảng nhưng thiếu TABLE DATA, có checksum khớp).
		String schemaOnlyDump = workDir + "/schema_only.dump";
		createDumpWithChecksum(schemaOnlyDump, "--format=custom", "--schema=public", "--schema-only", SOURCE_DB);
		ExecResult schemaOnlyRes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				schemaOnlyDump);
		assertThat(schemaOnlyRes.getExitCode()).as("Archive --schema-only phải bị từ chối").isNotZero();
		assertThat(schemaOnlyRes.getStderr()).contains("TABLE DATA");
		assertSentinelUnchanged(targetDb);

		// 4. Archive của ứng dụng Flyway khác trong schema public (có users và flyway_schema_history, có checksum khớp).
		String otherFlywayDb = "wrong_other_flyway_app_db";
		createDatabase(otherFlywayDb);
		try (Connection conn = openConnection(otherFlywayDb); Statement stmt = conn.createStatement()) {
			stmt.executeUpdate("CREATE TABLE users (id BIGSERIAL PRIMARY KEY, email TEXT NOT NULL)");
			stmt.executeUpdate("INSERT INTO users (email) VALUES ('other@example.com')");
			stmt.executeUpdate("""
					CREATE TABLE flyway_schema_history (
					    installed_rank INT PRIMARY KEY,
					    version VARCHAR(50),
					    description VARCHAR(200) NOT NULL,
					    type VARCHAR(20) NOT NULL,
					    script VARCHAR(1000) NOT NULL,
					    checksum INT,
					    installed_by VARCHAR(100) NOT NULL,
					    installed_on TIMESTAMP NOT NULL DEFAULT NOW(),
					    execution_time INT NOT NULL,
					    success BOOLEAN NOT NULL
					)
					""");
			stmt.executeUpdate("""
					INSERT INTO flyway_schema_history
					    (installed_rank, version, description, type, script, checksum, installed_by, execution_time, success)
					VALUES
					    (1, '1', 'init other app', 'SQL', 'V1__init_other_app.sql', 111, 'other', 5, TRUE)
					""");
		}
		String otherFlywayDump = workDir + "/other_flyway_app.dump";
		createDumpWithChecksum(otherFlywayDump, "--format=custom", "--schema=public", otherFlywayDb);
		ExecResult otherFlywayRes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				otherFlywayDump);
		assertThat(otherFlywayRes.getExitCode()).as("Archive của ứng dụng Flyway khác phải bị từ chối").isNotZero();
		assertThat(otherFlywayRes.getStderr()).contains("V1__create_users_table.sql");
		assertSentinelUnchanged(targetDb);

		// 5. Dump TeamSync thiếu dữ liệu (TABLE DATA) của một bảng nghiệp vụ (--exclude-table-data=public.tasks),
		// dù có .sha256 khớp và vẫn có đủ users + flyway_schema_history.
		String excludeTaskDataDump = workDir + "/exclude_tasks_data.dump";
		createDumpWithChecksum(
				excludeTaskDataDump, "--format=custom", "--schema=public", "--exclude-table-data=public.tasks",
				SOURCE_DB);
		ExecResult excludeTaskDataRes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				excludeTaskDataDump);
		assertThat(excludeTaskDataRes.getExitCode())
			.as("Dump thiếu TABLE DATA của public.tasks phải bị từ chối")
			.isNotZero();
		assertThat(excludeTaskDataRes.getStderr()).contains("TABLE DATA", "tasks");
		assertSentinelUnchanged(targetDb);

		// 6. Dump TeamSync thiếu cả cấu trúc lẫn dữ liệu của một bảng nghiệp vụ (--exclude-table=public.tasks),
		// dù flyway_schema_history đã ghi nhận migration V202611291909__create_tasks_table.sql và .sha256 khớp.
		String excludeTaskDump = workDir + "/exclude_tasks.dump";
		createDumpWithChecksum(
				excludeTaskDump, "--format=custom", "--schema=public", "--exclude-table=public.tasks", SOURCE_DB);
		ExecResult excludeTaskRes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				excludeTaskDump);
		assertThat(excludeTaskRes.getExitCode())
			.as("Dump thiếu bảng public.tasks đã có trong flyway_schema_history phải bị từ chối")
			.isNotZero();
		assertThat(excludeTaskRes.getStderr()).contains("tasks", "V202611291909__create_tasks_table.sql");
		assertSentinelUnchanged(targetDb);
	}

	@Test
	void backupAndRestoreSupportOlderTeamSyncBackupBeforeNewerMigrations() throws Exception {
		String legacyDb = "teamwork_v1_legacy";
		createDatabase(legacyDb);
		Flyway v1Flyway = Flyway.configure()
			.dataSource(jdbcUrlForDatabase(legacyDb), POSTGRES.getUsername(), POSTGRES.getPassword())
			.locations("classpath:db/migration")
			.target("1")
			.load();
		v1Flyway.migrate();

		try (Connection conn = openConnection(legacyDb);
				PreparedStatement ps = conn.prepareStatement(
						"INSERT INTO users (full_name, email, password_hash) VALUES (?, ?, ?)")) {
			ps.setString(1, "Người dùng V1");
			ps.setString(2, "legacy-v1@example.com");
			ps.setString(3, "$2a$10$legacyv1hash");
			ps.executeUpdate();
		}

		String legacyBackupDir = "/tmp/legacy-v1-backups";
		POSTGRES.execInContainer("rm", "-rf", legacyBackupDir);
		ExecResult backupRes = runScript(
				BACKUP_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", legacyDb, "BACKUP_DIR", legacyBackupDir));
		assertThat(backupRes.getExitCode())
			.as("Sao lưu bản V1 cũ phải thành công.\nstdout: %s\nstderr: %s", backupRes.getStdout(),
					backupRes.getStderr())
			.isZero();
		String legacyDump = findSingleDumpFile(legacyBackupDir);

		// Đích đã chạy đủ migration mới nhất; khôi phục bản V1 cũ phải đưa DB về đúng mốc V1.
		String targetDb = "teamwork_restore_to_v1";
		createDatabase(targetDb);
		migrateDatabase(targetDb);
		assertThat(tableExists(targetDb, "work_groups")).isTrue();
		assertThat(tableExists(targetDb, "meetings")).isTrue();

		ExecResult restoreRes = runScript(
				RESTORE_SCRIPT_CONTAINER,
				Map.of("PGDATABASE", targetDb),
				"--yes",
				legacyDump);
		assertThat(restoreRes.getExitCode())
			.as("Khôi phục bản V1 cũ phải thành công.\nstdout: %s\nstderr: %s", restoreRes.getStdout(),
					restoreRes.getStderr())
			.isZero();

		assertThat(tableExists(targetDb, "users")).isTrue();
		assertThat(tableExists(targetDb, "flyway_schema_history")).isTrue();
		assertThat(tableExists(targetDb, "work_groups")).isFalse();
		assertThat(tableExists(targetDb, "meetings")).isFalse();
		assertThat(queryLong(targetDb, "SELECT COUNT(*) FROM users")).isEqualTo(1L);
		assertThat(queryLong(targetDb, "SELECT COUNT(*) FROM flyway_schema_history")).isEqualTo(1L);
		try (Connection conn = openConnection(targetDb);
				PreparedStatement ps = conn.prepareStatement("SELECT email FROM users LIMIT 1");
				ResultSet rs = ps.executeQuery()) {
			assertThat(rs.next()).isTrue();
			assertThat(rs.getString(1)).isEqualTo("legacy-v1@example.com");
		}
		try (Connection conn = openConnection(targetDb);
				PreparedStatement ps = conn.prepareStatement("SELECT version FROM flyway_schema_history LIMIT 1");
				ResultSet rs = ps.executeQuery()) {
			assertThat(rs.next()).isTrue();
			assertThat(rs.getString(1)).isEqualTo("1");
		}
	}

	private static void assertSentinelUnchanged(String dbName) throws SQLException {
		assertThat(tableExists(dbName, "sentinel_guard")).isTrue();
		try (Connection conn = openConnection(dbName);
				PreparedStatement ps = conn.prepareStatement("SELECT marker FROM sentinel_guard WHERE id = 1");
				ResultSet rs = ps.executeQuery()) {
			assertThat(rs.next()).isTrue();
			assertThat(rs.getString(1)).isEqualTo("nguyen-ven");
		}
	}

	private static void assertRestoredDatabaseMatchesBaseline(String dbName) throws SQLException {
		for (String table : BUSINESS_TABLES) {
			assertThat(tableExists(dbName, table)).as("Bảng %s phải tồn tại", table).isTrue();
		}
		assertThat(tableExists(dbName, "flyway_schema_history")).isTrue();

		assertThat(queryLong(dbName, "SELECT COUNT(*) FROM users")).isEqualTo(2L);
		assertThat(queryLong(dbName, "SELECT COUNT(*) FROM work_groups")).isEqualTo(1L);
		assertThat(queryLong(dbName, "SELECT COUNT(*) FROM group_members")).isEqualTo(2L);
		assertThat(queryLong(dbName, "SELECT COUNT(*) FROM invitations")).isEqualTo(1L);
		assertThat(queryLong(dbName, "SELECT COUNT(*) FROM messages")).isEqualTo(1L);
		assertThat(queryLong(dbName, "SELECT COUNT(*) FROM resources")).isEqualTo(1L);
		assertThat(queryLong(dbName, "SELECT COUNT(*) FROM tasks")).isEqualTo(1L);
		assertThat(queryLong(dbName, "SELECT COUNT(*) FROM thread_messages")).isEqualTo(1L);
		assertThat(queryLong(dbName, "SELECT COUNT(*) FROM notifications")).isEqualTo(1L);
		assertThat(queryLong(dbName, "SELECT COUNT(*) FROM meetings")).isEqualTo(1L);
		assertThat(queryLong(dbName, "SELECT COUNT(*) FROM meeting_time_slots")).isEqualTo(2L);
		assertThat(queryLong(dbName, "SELECT COUNT(*) FROM meeting_participants")).isEqualTo(2L);
		assertThat(queryLong(dbName, "SELECT COUNT(*) FROM meeting_votes")).isEqualTo(2L);

		try (Connection conn = openConnection(dbName);
				PreparedStatement ps = conn.prepareStatement("SELECT name FROM work_groups LIMIT 1");
				ResultSet rs = ps.executeQuery()) {
			assertThat(rs.next()).isTrue();
			assertThat(rs.getString(1)).isEqualTo("Nhóm Sao Lưu");
		}

		try (Connection conn = openConnection(dbName);
				PreparedStatement ps = conn
					.prepareStatement("SELECT id, status, confirmed_slot_id FROM meetings WHERE id = ?")) {
			ps.setLong(1, sampleConfirmedMeetingId);
			try (ResultSet rs = ps.executeQuery()) {
				assertThat(rs.next()).isTrue();
				assertThat(rs.getString("status")).isEqualTo("CONFIRMED");
				assertThat(rs.getLong("confirmed_slot_id")).isEqualTo(sampleConfirmedSlotId);
			}
		}

		Flyway flyway = Flyway.configure()
			.dataSource(jdbcUrlForDatabase(dbName), POSTGRES.getUsername(), POSTGRES.getPassword())
			.locations("classpath:db/migration")
			.load();
		flyway.validate();
		assertThat(flyway.info().pending()).isEmpty();

		List<String> restoredVersions = Arrays.stream(flyway.info().applied())
			.map((info) -> info.getVersion().getVersion())
			.toList();
		assertThat(restoredVersions).containsExactlyElementsOf(baselineFlywayVersions);
	}

	private static Flyway migrateDatabase(String dbName) {
		Flyway flyway = Flyway.configure()
			.dataSource(jdbcUrlForDatabase(dbName), POSTGRES.getUsername(), POSTGRES.getPassword())
			.locations("classpath:db/migration")
			.load();
		flyway.migrate();
		return flyway;
	}

	private static void insertSampleData(String dbName) throws SQLException {
		Instant now = Instant.parse("2026-12-20T08:00:00Z");
		Instant expiresAt = now.plus(7, ChronoUnit.DAYS);
		Instant slot1Start = now.plus(2, ChronoUnit.HOURS);
		Instant slot1End = now.plus(3, ChronoUnit.HOURS);
		Instant slot2Start = now.plus(4, ChronoUnit.HOURS);
		Instant slot2End = now.plus(5, ChronoUnit.HOURS);

		try (Connection conn = openConnection(dbName)) {
			conn.setAutoCommit(false);
			try {
				long leaderId = insertAndReturnId(
						conn,
						"INSERT INTO users (full_name, email, password_hash) VALUES (?, ?, ?) RETURNING id",
						"Trưởng Nhóm",
						"leader@example.com",
						"$2a$10$sampleleaderhash");
				long memberId = insertAndReturnId(
						conn,
						"INSERT INTO users (full_name, email, password_hash) VALUES (?, ?, ?) RETURNING id",
						"Thành Viên",
						"member@example.com",
						"$2a$10$samplememberhash");
				sampleMaxUserId = Math.max(leaderId, memberId);

				long groupId = insertAndReturnId(
						conn,
						"INSERT INTO work_groups (name, description) VALUES (?, ?) RETURNING id",
						"Nhóm Sao Lưu",
						"Dữ liệu mẫu kiểm thử sao lưu và khôi phục");

				executeUpdate(
						conn,
						"INSERT INTO group_members (group_id, user_id, role) VALUES (?, ?, ?)",
						groupId,
						leaderId,
						"LEADER");
				executeUpdate(
						conn,
						"INSERT INTO group_members (group_id, user_id, role) VALUES (?, ?, ?)",
						groupId,
						memberId,
						"MEMBER");

				executeUpdate(
						conn,
						"INSERT INTO invitations (group_id, inviter_id, invitee_email, role, status, created_at, expires_at) "
								+ "VALUES (?, ?, ?, 'MEMBER', 'PENDING', ?, ?)",
						groupId,
						leaderId,
						"invitee@example.com",
						Timestamp.from(now),
						Timestamp.from(expiresAt));

				executeUpdate(
						conn,
						"INSERT INTO messages (group_id, sender_id, content, created_at) VALUES (?, ?, ?, ?)",
						groupId,
						leaderId,
						"Tin nhắn mẫu trước khi sao lưu",
						Timestamp.from(now));

				executeUpdate(
						conn,
						"INSERT INTO resources (group_id, uploader_id, file_name, description, content_type, size_bytes, storage_key, created_at) "
								+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
						groupId,
						leaderId,
						"tai-lieu.pdf",
						"Tài liệu kiểm thử",
						"application/pdf",
						2048L,
						"groups/" + groupId + "/sample-object-key",
						Timestamp.from(now));

				long taskId = insertAndReturnId(
						conn,
						"INSERT INTO tasks (group_id, title, description, due_date, status, assignee_id, creator_id, created_at, updated_at) "
								+ "VALUES (?, ?, ?, ?, 'IN_PROGRESS', ?, ?, ?, ?) RETURNING id",
						groupId,
						"Kiểm tra sao lưu",
						"Mô tả nhiệm vụ mẫu",
						LocalDate.of(2026, 12, 30),
						memberId,
						leaderId,
						Timestamp.from(now),
						Timestamp.from(now));

				executeUpdate(
						conn,
						"INSERT INTO thread_messages (group_id, target_type, target_id, sender_id, content, created_at) "
								+ "VALUES (?, 'TASK', ?, ?, ?, ?)",
						groupId,
						taskId,
						memberId,
						"Phản hồi thảo luận mẫu",
						Timestamp.from(now));

				executeUpdate(
						conn,
						"INSERT INTO notifications (recipient_id, group_id, type, target_type, target_id, content, is_read, read_at, created_at) "
								+ "VALUES (?, ?, 'TASK_ASSIGNED', 'TASK', ?, ?, FALSE, NULL, ?)",
						memberId,
						groupId,
						taskId,
						"Bạn được giao nhiệm vụ Kiểm tra sao lưu",
						Timestamp.from(now));

				long meetingId = insertAndReturnId(
						conn,
						"INSERT INTO meetings (group_id, creator_id, title, description, external_link, status, confirmed_slot_id, created_at, updated_at) "
								+ "VALUES (?, ?, ?, ?, ?, 'VOTING', NULL, ?, ?) RETURNING id",
						groupId,
						leaderId,
						"Họp chốt kế hoạch",
						"Kiểm tra khóa ngoại kép vòng",
						"https://meet.example.com/team-sync",
						Timestamp.from(now),
						Timestamp.from(now));

				long slot1Id = insertAndReturnId(
						conn,
						"INSERT INTO meeting_time_slots (meeting_id, start_time, end_time) VALUES (?, ?, ?) RETURNING id",
						meetingId,
						Timestamp.from(slot1Start),
						Timestamp.from(slot1End));
				long slot2Id = insertAndReturnId(
						conn,
						"INSERT INTO meeting_time_slots (meeting_id, start_time, end_time) VALUES (?, ?, ?) RETURNING id",
						meetingId,
						Timestamp.from(slot2Start),
						Timestamp.from(slot2End));

				executeUpdate(
						conn,
						"INSERT INTO meeting_participants (meeting_id, user_id) VALUES (?, ?)",
						meetingId,
						leaderId);
				executeUpdate(
						conn,
						"INSERT INTO meeting_participants (meeting_id, user_id) VALUES (?, ?)",
						meetingId,
						memberId);

				executeUpdate(
						conn,
						"INSERT INTO meeting_votes (slot_id, user_id, created_at) VALUES (?, ?, ?)",
						slot1Id,
						leaderId,
						Timestamp.from(now));
				executeUpdate(
						conn,
						"INSERT INTO meeting_votes (slot_id, user_id, created_at) VALUES (?, ?, ?)",
						slot2Id,
						memberId,
						Timestamp.from(now));

				// Chốt cuộc họp để kích hoạt khóa ngoại kép vòng fk_meetings_confirmed_slot.
				executeUpdate(
						conn,
						"UPDATE meetings SET status = 'CONFIRMED', confirmed_slot_id = ? WHERE id = ?",
						slot1Id,
						meetingId);

				conn.commit();
				sampleConfirmedMeetingId = meetingId;
				sampleConfirmedSlotId = slot1Id;
			}
			catch (SQLException ex) {
				conn.rollback();
				throw ex;
			}
		}
	}

	private static ExecResult runScript(String scriptPath, Map<String, String> extraEnv, String... args)
			throws Exception {
		List<String> cmd = new ArrayList<>();
		cmd.add("env");
		cmd.add("HOME=/root");
		cmd.add("PGHOST=127.0.0.1");
		cmd.add("PGPORT=5432");
		cmd.add("PGUSER=" + POSTGRES.getUsername());
		cmd.add("PGSSLMODE=disable");
		extraEnv.forEach((k, v) -> cmd.add(k + "=" + v));
		cmd.add("bash");
		cmd.add(scriptPath);
		cmd.addAll(Arrays.asList(args));
		return POSTGRES.execInContainer(cmd.toArray(String[]::new));
	}

	private static String findSingleDumpFile(String dir) throws Exception {
		ExecResult res = POSTGRES.execInContainer(
				"find", dir, "-maxdepth", "1", "-type", "f", "-name", "*.dump", "-print");
		assertThat(res.getExitCode()).isZero();
		List<String> files = Arrays.stream(res.getStdout().trim().split("\\R"))
			.filter((s) -> !s.isBlank())
			.toList();
		assertThat(files).hasSize(1);
		return files.getFirst();
	}

	private static boolean fileExists(String path) throws Exception {
		return POSTGRES.execInContainer("test", "-e", path).getExitCode() == 0;
	}

	private static void assertDirectoryIsEmpty(String dir) throws Exception {
		ExecResult res = POSTGRES.execInContainer("find", dir, "-mindepth", "1", "-print");
		assertThat(res.getExitCode()).isZero();
		assertThat(res.getStdout().trim()).as("Thư mục %s phải trống hoàn toàn (kể cả tệp ẩn .tmp.*)", dir).isEmpty();
	}

	private static void createDumpWithChecksum(String outputDumpPath, String... pgDumpArgs) throws Exception {
		List<String> cmd = new ArrayList<>();
		cmd.add("env");
		cmd.add("HOME=/root");
		cmd.add("PGHOST=127.0.0.1");
		cmd.add("PGPORT=5432");
		cmd.add("PGUSER=" + POSTGRES.getUsername());
		cmd.add("PGSSLMODE=disable");
		cmd.add("pg_dump");
		cmd.add("--file=" + outputDumpPath);
		cmd.addAll(Arrays.asList(pgDumpArgs));
		ExecResult dumpRes = POSTGRES.execInContainer(cmd.toArray(String[]::new));
		assertThat(dumpRes.getExitCode()).as("pg_dump lỗi: %s", dumpRes.getStderr()).isZero();

		ExecResult shaRes = POSTGRES.execInContainer(
				"bash",
				"-euo",
				"pipefail",
				"-c",
				"h=$(sha256sum \"$1\" | awk '{print $1}') && printf '%s  %s\\n' \"$h\" \"$(basename -- \"$1\")\" > \"$1.sha256\"",
				"bash",
				outputDumpPath);
		assertThat(shaRes.getExitCode()).as("Tạo .sha256 lỗi: %s", shaRes.getStderr()).isZero();
	}

	private static String fileMode(String path) throws Exception {
		ExecResult res = POSTGRES.execInContainer("stat", "-c", "%a", path);
		assertThat(res.getExitCode()).isZero();
		return res.getStdout().trim();
	}

	private static void createDatabase(String dbName) throws SQLException {
		try (Connection conn = DriverManager.getConnection(
				POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
				Statement stmt = conn.createStatement()) {
			stmt.executeUpdate("CREATE DATABASE \"" + dbName + "\"");
		}
	}

	private static Connection openConnection(String dbName) throws SQLException {
		return DriverManager.getConnection(jdbcUrlForDatabase(dbName), POSTGRES.getUsername(), POSTGRES.getPassword());
	}

	private static String jdbcUrlForDatabase(String dbName) {
		return String.format(
				"jdbc:postgresql://%s:%d/%s",
				POSTGRES.getHost(),
				POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT),
				dbName);
	}

	private static boolean tableExists(String dbName, String tableName) throws SQLException {
		try (Connection conn = openConnection(dbName);
				PreparedStatement ps = conn.prepareStatement(
						"SELECT EXISTS (SELECT 1 FROM information_schema.tables "
								+ "WHERE table_schema = 'public' AND table_name = ?)")) {
			ps.setString(1, tableName);
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				return rs.getBoolean(1);
			}
		}
	}

	private static long queryLong(String dbName, String sql) throws SQLException {
		try (Connection conn = openConnection(dbName);
				Statement stmt = conn.createStatement();
				ResultSet rs = stmt.executeQuery(sql)) {
			rs.next();
			return rs.getLong(1);
		}
	}

	private static long insertAndReturnId(Connection conn, String sql, Object... params) throws SQLException {
		try (PreparedStatement ps = conn.prepareStatement(sql)) {
			for (int i = 0; i < params.length; i++) {
				ps.setObject(i + 1, params[i]);
			}
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				return rs.getLong(1);
			}
		}
	}

	private static void executeUpdate(Connection conn, String sql, Object... params) throws SQLException {
		try (PreparedStatement ps = conn.prepareStatement(sql)) {
			for (int i = 0; i < params.length; i++) {
				ps.setObject(i + 1, params[i]);
			}
			ps.executeUpdate();
		}
	}

}
