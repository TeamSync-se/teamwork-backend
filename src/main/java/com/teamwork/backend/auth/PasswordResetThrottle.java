package com.teamwork.backend.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

/**
 * Mỗi tài khoản nhận tối đa một email đặt lại mật khẩu trong {@link #INTERVAL}, để không dùng API quên mật khẩu gửi thư
 * rác tới hộp thư người khác (#36). Giữ trong bộ nhớ: khởi động lại backend thì tính lại từ đầu.
 */
@Component
class PasswordResetThrottle {

	static final Duration INTERVAL = Duration.ofSeconds(60);

	private final Clock clock;

	private final Map<Long, Instant> lastRequestedAt = new HashMap<>();

	PasswordResetThrottle(Clock clock) {
		this.clock = clock;
	}

	/** Trả {@code true} và tính một lượt khi được phép gửi. Bỏ các lượt đã quá hạn để bộ nhớ không lớn dần. */
	synchronized boolean tryAcquire(Long userId) {
		Instant now = this.clock.instant();
		this.lastRequestedAt.values().removeIf((requestedAt) -> !now.isBefore(requestedAt.plus(INTERVAL)));
		return this.lastRequestedAt.putIfAbsent(userId, now) == null;
	}

}
