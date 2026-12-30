package com.teamwork.backend.common.demo;

import java.time.Clock;

import com.teamwork.backend.config.InvitationProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Điều kiện chạy dữ liệu mẫu (#33): phải bật profile {@code demo} <b>và</b> đặt {@code DEMO_SEED_ENABLED=true}. Profile
 * {@code prod} luôn chặn seed, kể cả khi hai điều kiện trên đều có.
 * <p>
 * Điều kiện phải đặt trên từng lớp lồng, không đặt ở lớp ngoài: component scan nhận lớp lồng như cấu hình riêng và bỏ
 * qua điều kiện của lớp ngoài.
 */
@Configuration(proxyBeanMethods = false)
public class DemoSeedConfig {

	private static final Logger log = LoggerFactory.getLogger(DemoSeedConfig.class);

	static final String BLOCKED_IN_PROD = "Dữ liệu mẫu đã bị chặn: DEMO_SEED_ENABLED=true không có tác dụng khi bật profile prod";

	/** {@link ApplicationRunner} chạy khi context đã sẵn sàng, tức là sau khi Flyway chạy xong các migration. */
	@Configuration(proxyBeanMethods = false)
	@Profile("demo & !prod")
	@ConditionalOnProperty(name = "app.demo.seed.enabled", havingValue = "true")
	@EnableConfigurationProperties({ DemoSeedProperties.class, InvitationProperties.class })
	static class Enabled {

		@Bean
		DemoSeeder demoSeeder(JdbcClient jdbcClient, PlatformTransactionManager transactionManager,
				PasswordEncoder passwordEncoder, Clock clock, DemoSeedProperties properties,
				InvitationProperties invitationProperties) {
			return new DemoSeeder(jdbcClient, new TransactionTemplate(transactionManager), passwordEncoder, clock,
					properties, invitationProperties.ttl());
		}

	}

	@Configuration(proxyBeanMethods = false)
	@Profile("prod")
	@ConditionalOnProperty(name = "app.demo.seed.enabled", havingValue = "true")
	static class Blocked {

		@Bean
		ApplicationRunner demoSeedBlockedNotice() {
			return (args) -> log.warn(BLOCKED_IN_PROD);
		}

	}

}
