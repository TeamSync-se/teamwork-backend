package com.teamwork.backend.config;

import java.time.Clock;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cấu hình đồng hồ dùng chung cho toàn backend, chuẩn hóa so sánh thời điểm hiện tại theo giờ UTC và cho phép
 * thay thế bằng {@code Clock.fixed(...)} trong kiểm thử.
 */
@Configuration(proxyBeanMethods = false)
public class TimeConfig {

	@Bean
	@ConditionalOnMissingBean
	Clock systemClock() {
		return Clock.systemUTC();
	}

}
