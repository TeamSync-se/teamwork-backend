package com.teamwork.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.ResourcePropertySource;

/**
 * Thời hạn lời mời lấy từ biến tùy chọn {@code INVITATION_TTL}, mặc định 7 ngày; giá trị không dương thì backend
 * không khởi động (#35).
 */
class InvitationPropertiesTests {

	/** Nạp {@code application.properties} thật của ứng dụng, như khi backend khởi động. */
	private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
		.withUserConfiguration(InvitationConfig.class)
		.withInitializer((context) -> context.getEnvironment()
			.getPropertySources()
			.addLast(applicationProperties()));

	@Test
	void ttlDefaultsToSevenDays() {
		this.contextRunner.run((context) -> assertThat(context.getBean(InvitationProperties.class).ttl())
			.isEqualTo(Duration.ofDays(7)));
	}

	@Test
	void ttlIsReadFromInvitationTtlEnvironmentVariable() {
		this.contextRunner.withPropertyValues("INVITATION_TTL=P3D")
			.run((context) -> assertThat(context.getBean(InvitationProperties.class).ttl())
				.isEqualTo(Duration.ofDays(3)));
	}

	@ParameterizedTest
	@ValueSource(strings = { "PT0S", "-P1D", "" })
	void nonPositiveOrEmptyTtlStopsStartup(String ttl) {
		this.contextRunner.withPropertyValues("INVITATION_TTL=" + ttl)
			.run((context) -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("INVITATION_TTL phải là thời lượng dương"));
	}

	private static ResourcePropertySource applicationProperties() {
		try {
			return new ResourcePropertySource(new ClassPathResource("application.properties"));
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

}
