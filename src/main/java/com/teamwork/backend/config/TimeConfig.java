package com.teamwork.backend.config;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cấu hình bean {@link Clock} dùng chung duy nhất cho toàn backend theo múi giờ {@code Asia/Ho_Chi_Minh}, để vừa
 * giữ nguyên {@code Instant.now(clock)} theo UTC cho phân hệ cuộc họp (#27–#31), vừa tính đúng ngày hiện tại
 * {@code LocalDate.now(clock)} ở bộ định thời nhắc hạn nhiệm vụ (#26) mà không bị lệch trong khung 00:00–06:59 giờ
 * Việt Nam. Các phân hệ khác chỉ inject lại {@link Clock}; kiểm thử ghi đè qua {@code @Primary}.
 */
@Configuration(proxyBeanMethods = false)
public class TimeConfig {

	private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

	@Bean
	Clock systemClock() {
		return Clock.system(VIETNAM_ZONE);
	}

}
