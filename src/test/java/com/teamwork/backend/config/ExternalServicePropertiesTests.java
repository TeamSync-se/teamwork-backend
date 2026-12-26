package com.teamwork.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.time.Duration;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.core.io.support.ResourcePropertySource;

/**
 * Khóa dịch vụ ngoài (R2, AI, email) chỉ được tham chiếu bằng tên biến môi trường trong
 * {@code application.properties}, được gom vào các lớp {@code @ConfigurationProperties} và được kiểm tra khi khởi
 * động.
 * <p>
 * Các test nạp {@code application.properties} thật của ứng dụng, rồi đặt biến như biến môi trường. Biến nào test
 * không cần thì đặt rỗng, để kết quả không phụ thuộc biến môi trường có sẵn trên máy chạy test.
 */
class ExternalServicePropertiesTests {

	/** Giá trị tham chiếu biến môi trường, ví dụ {@code ${R2_BUCKET:}} hoặc {@code ${CORS_ALLOWED_ORIGINS:...}}. */
	private static final Pattern VARIABLE_REFERENCE = Pattern.compile("\\$\\{[A-Z][A-Z0-9_]*(:[^}]*)?}");

	/** Tham chiếu biến môi trường không kèm giá trị mặc định, ví dụ {@code ${R2_SECRET_ACCESS_KEY:}}. */
	private static final Pattern VARIABLE_REFERENCE_WITHOUT_DEFAULT = Pattern.compile("\\$\\{[A-Z][A-Z0-9_]*:?}");

	private static final Pattern SENSITIVE_KEY = Pattern.compile(".*(secret|password|key).*");

	/**
	 * Mật khẩu mặc định {@code teamwork} là mật khẩu của PostgreSQL chạy bằng Docker trên máy dev, đã có công khai
	 * trong {@code compose.yaml}; khi triển khai thì đặt biến {@code DB_PASSWORD}.
	 */
	private static final Set<String> KEYS_WITH_PUBLIC_DEV_DEFAULT = Set.of("spring.datasource.password");

	private static final String[] TEST_SERVICE_VARIABLES = { "R2_ACCOUNT_ID=test-account", "R2_ACCESS_KEY_ID=test-access",
			"R2_SECRET_ACCESS_KEY=test-secret", "R2_BUCKET=test-bucket", "AI_API_KEY=test-ai-key", "AI_MODEL=test-model",
			"MAIL_HOST=", "MAIL_PORT=", "MAIL_USERNAME=", "MAIL_PASSWORD=", "MAIL_FROM=",
			"FRONTEND_URL=" };

	private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
		.withUserConfiguration(ExternalServicesConfig.class)
		.withInitializer((context) -> context.getEnvironment()
			.getPropertySources()
			.addLast(applicationPropertiesSource()))
		.withPropertyValues(TEST_SERVICE_VARIABLES);

	@Test
	void appPropertiesOnlyReferenceEnvironmentVariables() {
		Properties properties = applicationProperties();

		assertThat(properties.stringPropertyNames()).filteredOn((key) -> key.startsWith("app."))
			.isNotEmpty()
			.allSatisfy((key) -> assertThat(properties.getProperty(key)).as(key).matches(VARIABLE_REFERENCE));
	}

	@Test
	void sensitivePropertiesHaveNoDefaultValue() {
		Properties properties = applicationProperties();

		assertThat(properties.stringPropertyNames())
			.filteredOn((key) -> SENSITIVE_KEY.matcher(key).matches() && !KEYS_WITH_PUBLIC_DEV_DEFAULT.contains(key))
			.contains("app.storage.secret-access-key", "app.ai.api-key", "app.mail.password")
			.allSatisfy((key) -> assertThat(properties.getProperty(key)).as(key)
				.matches(VARIABLE_REFERENCE_WITHOUT_DEFAULT));
	}

	@Test
	void environmentVariablesAreBoundToProperties() {
		this.contextRunner
			.withPropertyValues("R2_ACCOUNT_ID=tai-khoan", "R2_ACCESS_KEY_ID=ma-khoa", "R2_SECRET_ACCESS_KEY=khoa-bi-mat",
					"R2_BUCKET=teamwork-dev", "AI_API_KEY=khoa-ai", "AI_MODEL=model-tom-tat",
					"AI_BASE_URL=http://localhost:8089", "AI_TIMEOUT=5s", "MAIL_HOST=smtp.example.com", "MAIL_PORT=587", "MAIL_USERNAME=nhom@example.com",
					"MAIL_PASSWORD=mat-khau-smtp", "MAIL_FROM=gui@example.com", "FRONTEND_URL=https://teamsync.example.com/")
			.run((context) -> {
				assertThat(context.getBean(StorageProperties.class))
					.isEqualTo(new StorageProperties("tai-khoan", "ma-khoa", "khoa-bi-mat", "teamwork-dev"));
				assertThat(context.getBean(AiProperties.class))
					.isEqualTo(new AiProperties("khoa-ai", "model-tom-tat", URI.create("http://localhost:8089"),
							Duration.ofSeconds(5)));
				assertThat(context.getBean(MailProperties.class))
					.isEqualTo(new MailProperties("smtp.example.com", 587, "nhom@example.com", "mat-khau-smtp",
							"gui@example.com", "https://teamsync.example.com"));
			});
	}

	@ParameterizedTest
	@ValueSource(strings = { "R2_ACCOUNT_ID", "R2_ACCESS_KEY_ID", "R2_SECRET_ACCESS_KEY", "R2_BUCKET" })
	void missingStorageVariableStopsStartup(String variable) {
		this.contextRunner.withPropertyValues(variable + "=").run(context ->
			assertThat(context).hasFailed().getFailure().rootCause().hasMessageContaining(variable));
	}

	@ParameterizedTest
	@ValueSource(strings = { "AI_API_KEY", "AI_MODEL", "AI_BASE_URL", "AI_TIMEOUT" })
	void missingAiVariableStopsStartup(String variable) {
		this.contextRunner.withPropertyValues(variable + "=").run(context ->
			assertThat(context).hasFailed().getFailure().rootCause().hasMessageContaining(variable));
	}

	@Test
	void aiBaseUrlAndTimeoutHaveDefaults() {
		this.contextRunner.run((context) -> {
			assertThat(context).hasNotFailed();
			AiProperties ai = context.getBean(AiProperties.class);
			assertThat(ai.baseUrl()).isEqualTo(URI.create("https://generativelanguage.googleapis.com"));
			assertThat(ai.timeout()).isEqualTo(Duration.ofSeconds(30));
		});
	}

	@ParameterizedTest
	@ValueSource(strings = { "khong-phai-url", "/v1beta", "ftp://example.com", "https:///v1beta" })
	void invalidAiBaseUrlStopsStartup(String value) {
		this.contextRunner.withPropertyValues("AI_BASE_URL=" + value)
			.run((context) -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining(AiProperties.INVALID_BASE_URL));
	}

	@ParameterizedTest
	@ValueSource(strings = { "0s", "-5s" })
	void nonPositiveAiTimeoutStopsStartup(String value) {
		this.contextRunner.withPropertyValues("AI_TIMEOUT=" + value)
			.run((context) -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining(AiProperties.INVALID_TIMEOUT));
	}

	@Test
	void mailVariablesAreOptional() {
		this.contextRunner.run((context) -> {
			assertThat(context).hasNotFailed();
			MailProperties mail = context.getBean(MailProperties.class);
			assertThat(mail.port()).isNull();
			assertThat(mail.enabled()).isFalse();
			assertThat(mail.frontendUrl()).isEqualTo("http://localhost:3000");
		});
	}

	@Test
	void mailPortAndSenderHaveDefaults() {
		this.contextRunner
			.withPropertyValues("MAIL_HOST=smtp.example.com", "MAIL_USERNAME=nhom@example.com",
					"MAIL_PASSWORD=mat-khau-smtp")
			.run((context) -> {
				MailProperties mail = context.getBean(MailProperties.class);
				assertThat(mail.enabled()).isTrue();
				assertThat(mail.portOrDefault()).isEqualTo(587);
				assertThat(mail.from()).isEqualTo("nhom@example.com");
			});
	}

	@ParameterizedTest
	@ValueSource(strings = { "MAIL_USERNAME", "MAIL_PASSWORD" })
	void mailHostWithoutAccountStopsStartup(String missingVariable) {
		this.contextRunner
			.withPropertyValues("MAIL_HOST=smtp.example.com", "MAIL_USERNAME=nhom@example.com",
					"MAIL_PASSWORD=mat-khau-smtp", missingVariable + "=")
			.run((context) -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("chưa đặt biến môi trường " + missingVariable + ";")
				.hasMessageNotContaining("mat-khau-smtp"));
	}

	@Test
	void invalidMailPortStopsStartup() {
		this.contextRunner.withPropertyValues("MAIL_PORT=70000")
			.run((context) -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining(MailProperties.INVALID_PORT));
	}

	@Test
	void toStringDoesNotRevealSecrets() {
		assertThat(new StorageProperties("tai-khoan", "ma-khoa-r2", "khoa-bi-mat-r2", "teamwork-dev").toString())
			.contains("tai-khoan", "teamwork-dev")
			.doesNotContain("ma-khoa-r2", "khoa-bi-mat-r2");
		assertThat(new AiProperties("khoa-ai-bi-mat", "model-tom-tat",
				URI.create("https://generativelanguage.googleapis.com"), Duration.ofSeconds(30))
			.toString()).contains("model-tom-tat").doesNotContain("khoa-ai-bi-mat");
		assertThat(new MailProperties("smtp.example.com", 587, "nhom@example.com", "mat-khau-smtp", null, null).toString())
			.contains("smtp.example.com", "nhom@example.com")
			.doesNotContain("mat-khau-smtp");
	}

	private static Properties applicationProperties() {
		try {
			return PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	private static ResourcePropertySource applicationPropertiesSource() {
		try {
			return new ResourcePropertySource(new ClassPathResource("application.properties"));
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

}
