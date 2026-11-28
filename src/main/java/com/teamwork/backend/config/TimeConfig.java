package com.teamwork.backend.config;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cấu hình đồng hồ dùng chung cho toàn backend theo múi giờ {@code Asia/Ho_Chi_Minh}, để vừa giữ nguyên
 * {@code Instant.now(clock)} theo UTC cho phân hệ cuộc họp (#27–#31), vừa tính đúng ngày hiện tại
 * {@code LocalDate.now(clock)} ở bộ định thời nhắc hạn nhiệm vụ (#26) mà không bị lệch trong khung 00:00–06:59
 * giờ Việt Nam hay xung đột bean {@code @ConditionalOnMissingBean}.
 */
@Configuration(proxyBeanMethods = false)
public class TimeConfig {

	private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

	@Bean
	@ConditionalOnMissingBean
	Clock systemClock() {
		return Clock.system(VIETNAM_ZONE);
	}

}
