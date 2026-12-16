package com.teamwork.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * Kiểm tra cấu hình đóng gói và chạy bằng Docker Compose của issue #5: {@code Dockerfile} nhiều giai đoạn,
 * user không phải root, {@code .dockerignore}, profile tự chọn trong {@code compose.yaml} và hướng dẫn
 * trong {@code README.md}.
 */
class DockerConfigurationTests {

	@Test
	void dockerfileBuildsWithJdk21AndRunsOnJre21AsNonRootUser() throws IOException {
		List<String> instructions = Files.readAllLines(Path.of("Dockerfile"), StandardCharsets.UTF_8)
			.stream()
			.map(String::trim)
			.filter((line) -> !line.isEmpty() && !line.startsWith("#"))
			.toList();

		List<String> fromLines = instructions.stream()
			.filter((line) -> line.toUpperCase(Locale.ROOT).startsWith("FROM "))
			.toList();
		assertThat(fromLines).hasSizeGreaterThanOrEqualTo(2);
		assertThat(fromLines.getFirst()).contains("eclipse-temurin:21-jdk");
		assertThat(fromLines.getLast()).contains("eclipse-temurin:21-jre");

		int lastFromIndex = -1;
		for (int i = 0; i < instructions.size(); i++) {
			if (instructions.get(i).toUpperCase(Locale.ROOT).startsWith("FROM ")) {
				lastFromIndex = i;
			}
		}
		List<String> finalStage = instructions.subList(lastFromIndex + 1, instructions.size());
		List<String> userDirectives = finalStage.stream()
			.filter((line) -> line.toUpperCase(Locale.ROOT).startsWith("USER "))
			.toList();
		assertThat(userDirectives).isNotEmpty();
		String runtimeUser = userDirectives.getLast().substring("USER ".length()).trim();
		assertThat(runtimeUser).isNotBlank().isNotEqualTo("root").isNotEqualTo("0");
	}

	@Test
	void dockerignoreExcludesTargetGitAndEnvFiles() throws IOException {
		List<String> rules = Files.readAllLines(Path.of(".dockerignore"), StandardCharsets.UTF_8)
			.stream()
			.map(String::trim)
			.filter((line) -> !line.isEmpty() && !line.startsWith("#"))
			.toList();

		assertThat(rules).contains("target/", ".git/", ".env");
	}

	@Test
	@SuppressWarnings("unchecked")
	void composeConfiguresOptInBackendProfileAndPostgresServiceConnection() throws IOException {
		String composeYaml = Files.readString(Path.of("compose.yaml"), StandardCharsets.UTF_8);
		Map<String, Object> root = new Yaml().load(composeYaml);
		Map<String, Object> services = (Map<String, Object>) root.get("services");
		assertThat(services).containsKeys("postgres", "backend");

		Map<String, Object> postgres = (Map<String, Object>) services.get("postgres");
		assertThat(postgres).doesNotContainKey("profiles");
		Map<String, Object> postgresHealthcheck = (Map<String, Object>) postgres.get("healthcheck");
		assertThat(postgresHealthcheck).isNotNull();
		assertThat(String.valueOf(postgresHealthcheck.get("test"))).contains("pg_isready");

		Map<String, Object> backend = (Map<String, Object>) services.get("backend");
		assertThat((List<String>) backend.get("profiles")).containsExactly("backend");

		Map<String, Object> dependsOn = (Map<String, Object>) backend.get("depends_on");
		Map<String, Object> postgresDependency = (Map<String, Object>) dependsOn.get("postgres");
		assertThat(postgresDependency.get("condition")).isEqualTo("service_healthy");

		Map<String, Object> environment = (Map<String, Object>) backend.get("environment");
		assertThat(environment).containsEntry("DB_URL", "jdbc:postgresql://postgres:5432/teamwork");
		assertThat(environment).containsKeys("DB_USERNAME", "DB_PASSWORD");
		assertThat(environment).containsEntry("JWT_SECRET", "${JWT_SECRET:-}");
		// Compose chỉ dùng .env để thay biến, không tự đưa biến vào container: biến AI nào cũng phải khai báo ở đây.
		// AI_BASE_URL, AI_TIMEOUT cần giá trị mặc định vì chuỗi rỗng làm Spring bỏ qua mặc định và backend dừng.
		assertThat(environment).containsEntry("AI_API_KEY", "${AI_API_KEY:-}")
			.containsEntry("AI_MODEL", "${AI_MODEL:-}")
			.containsEntry("AI_BASE_URL", "${AI_BASE_URL:-https://generativelanguage.googleapis.com}")
			.containsEntry("AI_TIMEOUT", "${AI_TIMEOUT:-30s}");
	}

	@Test
	void readmeDocumentsSingleComposeCommandAndHealthEndpoint() throws IOException {
		String readme = Files.readString(Path.of("README.md"), StandardCharsets.UTF_8);

		assertThat(readme).contains("docker compose --profile backend up -d --build --wait");
		assertThat(readme).contains("/api/health");
	}

}
