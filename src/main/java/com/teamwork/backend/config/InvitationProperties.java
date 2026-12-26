package com.teamwork.backend.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình lời mời vào nhóm, đọc từ {@code app.invitations.*} trong {@code application.properties} (issue #35).
 *
 * @param ttl thời hạn của một lời mời, tính từ lúc gửi ({@code INVITATION_TTL}, ISO 8601 Duration, mặc định
 * {@code P7D}); phải dương, nếu không backend không khởi động
 */
@ConfigurationProperties("app.invitations")
public record InvitationProperties(Duration ttl) {

	public InvitationProperties {
		if (ttl == null || ttl.isZero() || ttl.isNegative()) {
			throw new IllegalArgumentException(
					"INVITATION_TTL phải là thời lượng dương theo ISO 8601, ví dụ P7D (7 ngày); xem README.md");
		}
	}

}
