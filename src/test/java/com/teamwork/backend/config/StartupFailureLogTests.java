package com.teamwork.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatException;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Cấu hình sai thì backend dừng ngay khi khởi động, và thông báo lỗi Spring Boot in ra log không chứa giá trị khóa.
 * <p>
 * Test khởi động {@link SpringApplication} thật, vì thông báo "APPLICATION FAILED TO START" chỉ được in khi chạy
 * qua {@link SpringApplication}. Chỉ nạp {@code application.properties} của ứng dụng; biến đặt bằng tham số dòng
 * lệnh được ưu tiên hơn cả biến môi trường lẫn file {@code .env} của máy chạy test.
 */
@ExtendWith(OutputCaptureExtension.class)
class StartupFailureLogTests {

	private static final String MAIL_PASSWORD = "mat-khau-smtp-khong-duoc-xuat-hien-trong-log";

	private static final String AI_API_KEY = "khoa-ai-khong-duoc-xuat-hien-trong-log";

	@Test
	void failedStartupDoesNotWriteSecretsToLog(CapturedOutput output) {
		assertThatException().isThrownBy(() -> start("--MAIL_PORT=70000", "--MAIL_PASSWORD=" + MAIL_PASSWORD));

		assertThat(output).contains("APPLICATION FAILED TO START")
			.contains(MailProperties.INVALID_PORT)
			.doesNotContain(MAIL_PASSWORD);
	}

	@Test
	void invalidAiConfigurationDoesNotWriteApiKeyToLog(CapturedOutput output) {
		assertThatException().isThrownBy(() -> start("--AI_TIMEOUT=0s"));

		assertThat(output).contains("APPLICATION FAILED TO START")
			.contains(AiProperties.INVALID_TIMEOUT)
			.doesNotContain(AI_API_KEY);
	}

	private static void start(String... args) {
		SpringApplication application = new SpringApplication(ExternalServicesConfig.class);
		application.setWebApplicationType(WebApplicationType.NONE);
		String[] allArgs = Stream
			.concat(Stream.of("--spring.config.location=classpath:/application.properties", "--R2_ACCOUNT_ID=test-account",
					"--R2_ACCESS_KEY_ID=test-access", "--R2_SECRET_ACCESS_KEY=test-secret", "--R2_BUCKET=test-bucket",
					"--AI_API_KEY=" + AI_API_KEY, "--AI_MODEL=test-model"), Stream.of(args))
			.toArray(String[]::new);
		application.run(allArgs).close();
	}

}
