package com.teamwork.backend.common.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatException;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;

import java.time.Clock;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.ComponentScan.Filter;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Điều kiện bật dữ liệu mẫu và kiểm tra {@code DEMO_PASSWORD} (#33). Khởi động {@link SpringApplication} thật với
 * {@code application.properties} của ứng dụng để kiểm tra cả tên biến môi trường lẫn nội dung log; CSDL là bản giả để
 * biết seeder có chạm tới hay không.
 */
@ExtendWith(OutputCaptureExtension.class)
class DemoSeedConditionTests {

	private static final String PASSWORD = "mat-khau-demo-khong-duoc-lo";

	private static JdbcClient jdbcClient;

	@BeforeEach
	void resetDatabaseMock() {
		jdbcClient = mock(JdbcClient.class, RETURNS_DEEP_STUBS);
	}

	@Test
	void defaultConfigurationDoesNotSeedAndDoesNotNeedPassword() {
		start();

		assertThat(databaseTouched()).isFalse();
	}

	@ParameterizedTest
	@CsvSource({ "demo,false", "'',true", "dev,true", "prod,false", "'demo,prod',false" })
	void missingConditionDoesNotSeedAndDoesNotNeedPassword(String profiles, String enabled) {
		start("--spring.profiles.active=" + profiles, "--DEMO_SEED_ENABLED=" + enabled);

		assertThat(databaseTouched()).isFalse();
	}

	@Test
	void seedsWhenDemoProfileAndFlagAreBothSet(CapturedOutput output) {
		start("--spring.profiles.active=demo", "--DEMO_SEED_ENABLED=true", "--DEMO_PASSWORD=" + PASSWORD);

		assertThat(databaseTouched()).isTrue();
		assertThat(output).doesNotContain(PASSWORD).doesNotContain(DemoSeedConfig.BLOCKED_IN_PROD);
	}

	@Test
	void demoProfileWithoutFlagDoesNotSeedAndDoesNotNeedPassword() {
		start("--spring.profiles.active=demo");

		assertThat(databaseTouched()).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "--DEMO_SEED_ENABLED=false" })
	void prodProfileWithoutSeedRequestDoesNotWarn(String flag, CapturedOutput output) {
		start("--spring.profiles.active=prod", flag);

		assertThat(databaseTouched()).isFalse();
		assertThat(output).doesNotContain(DemoSeedConfig.BLOCKED_IN_PROD);
	}

	@ParameterizedTest
	@ValueSource(strings = { "prod", "demo,prod", "prod,demo" })
	void prodProfileBlocksSeedAndSaysSo(String profiles, CapturedOutput output) {
		start("--spring.profiles.active=" + profiles, "--DEMO_SEED_ENABLED=true", "--DEMO_PASSWORD=" + PASSWORD);

		assertThat(databaseTouched()).isFalse();
		assertThat(output).contains(DemoSeedConfig.BLOCKED_IN_PROD).doesNotContain(PASSWORD);
	}

	@Test
	void missingPasswordStopsStartupBeforeWriting(CapturedOutput output) {
		assertStartupFails("", output);

		assertThat(output).contains("chưa đặt mật khẩu");
	}

	/** Quá ngắn, quá 64 ký tự, và 25 ký tự nhưng 75 byte UTF-8. */
	@Test
	void invalidPasswordStopsStartupWithoutLeakingIt(CapturedOutput output) {
		for (String password : new String[] { "ngan-7k", "x".repeat(65), "ệ".repeat(25) }) {
			assertStartupFails(password, output);

			assertThat(output).doesNotContain(password);
		}
	}

	@Test
	void acceptsPasswordAtLimits() {
		for (String password : new String[] { "x".repeat(8), "x".repeat(64), "ệ".repeat(24) }) {
			assertThat(new DemoSeedProperties(password).toString()).doesNotContain(password);
		}
	}

	private static void assertStartupFails(String password, CapturedOutput output) {
		assertThatException().isThrownBy(
				() -> start("--spring.profiles.active=demo", "--DEMO_SEED_ENABLED=true", "--DEMO_PASSWORD=" + password));
		assertThat(output).contains("APPLICATION FAILED TO START").contains(DemoSeedProperties.INVALID_PASSWORD);
		assertThat(databaseTouched()).isFalse();
	}

	private static boolean databaseTouched() {
		return !mockingDetails(jdbcClient).getInvocations().isEmpty();
	}

	private static void start(String... args) {
		SpringApplication application = new SpringApplication(ScannedPackage.class, Collaborators.class);
		application.setWebApplicationType(WebApplicationType.NONE);
		String[] allArgs = Stream
			.concat(Stream.of("--spring.config.location=classpath:/application.properties"), Stream.of(args))
			.toArray(String[]::new);
		try (ConfigurableApplicationContext context = application.run(allArgs)) {
			assertThat(context.isActive()).isTrue();
		}
	}

	/**
	 * Nạp cấu hình bằng component scan như {@code @SpringBootApplication}, không nạp thẳng {@link DemoSeedConfig}: scan
	 * nhận cả các lớp lồng và không xét điều kiện đặt ở lớp ngoài.
	 */
	@Configuration(proxyBeanMethods = false)
	@ComponentScan(basePackageClasses = DemoSeedConfig.class,
			excludeFilters = @Filter(type = FilterType.REGEX, pattern = ".*Tests.*"))
	static class ScannedPackage {

	}

	@Configuration(proxyBeanMethods = false)
	static class Collaborators {

		@Bean
		JdbcClient jdbcClient() {
			return jdbcClient;
		}

		@Bean
		PlatformTransactionManager transactionManager() {
			return mock(PlatformTransactionManager.class);
		}

		@Bean
		PasswordEncoder passwordEncoder() {
			return mock(PasswordEncoder.class);
		}

		@Bean
		Clock clock() {
			return Clock.systemUTC();
		}

	}

}
