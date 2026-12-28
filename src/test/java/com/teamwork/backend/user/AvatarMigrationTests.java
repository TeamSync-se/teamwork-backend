package com.teamwork.backend.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import com.teamwork.backend.TestcontainersConfiguration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AvatarMigrationTests {

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void addsNullableAvatarKeyColumnToExistingUsers() {
		String schema = "test_avatar_mig_" + UUID.randomUUID().toString().replace("-", "");
		this.jdbcTemplate.execute("CREATE SCHEMA " + schema);
		try {
			Flyway.configure()
				.dataSource(this.dataSource)
				.schemas(schema)
				.locations("classpath:db/migration")
				.target("202612271557")
				.load()
				.migrate();

			this.jdbcTemplate.update(
					"INSERT INTO " + schema + ".users (full_name, email, password_hash) VALUES (?, ?, ?)",
					"Nguyễn Văn A", "a@example.com", "$2a$10$hash");

			Flyway.configure()
				.dataSource(this.dataSource)
				.schemas(schema)
				.locations("classpath:db/migration")
				.load()
				.migrate();

			String avatarKey = this.jdbcTemplate.queryForObject(
					"SELECT avatar_key FROM " + schema + ".users WHERE email = ?", String.class, "a@example.com");
			assertThat(avatarKey).isNull();

			Map<String, Object> column = this.jdbcTemplate.queryForMap(
					"SELECT data_type, character_maximum_length, is_nullable FROM information_schema.columns "
							+ "WHERE table_schema = ? AND table_name = 'users' AND column_name = 'avatar_key'",
					schema);
			assertThat(column).containsEntry("data_type", "character varying")
				.containsEntry("character_maximum_length", 500)
				.containsEntry("is_nullable", "YES");
		}
		finally {
			this.jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
		}
	}

}
