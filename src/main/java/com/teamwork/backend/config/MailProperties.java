package com.teamwork.backend.config;

import java.util.ArrayList;
import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Cấu hình gửi email qua SMTP (#34), đọc từ các khóa {@code app.mail.*} trong {@code application.properties}, lấy giá
 * trị từ các biến môi trường {@code MAIL_*} và {@code FRONTEND_URL}.
 * <p>
 * Mọi biến đều tùy chọn: để trống {@code MAIL_HOST} thì backend không gửi email nhưng vẫn chạy bình thường. Đã đặt
 * {@code MAIL_HOST} thì phải có đủ tài khoản và mật khẩu, thiếu thì backend dừng ngay khi khởi động.
 *
 * @param host máy chủ SMTP ({@code MAIL_HOST}); để trống thì tắt gửi email
 * @param port cổng SMTP ({@code MAIL_PORT}); để trống thì dùng {@value #DEFAULT_PORT}
 * @param username tài khoản đăng nhập SMTP ({@code MAIL_USERNAME})
 * @param password mật khẩu SMTP ({@code MAIL_PASSWORD})
 * @param from địa chỉ người gửi ({@code MAIL_FROM}); để trống thì dùng {@code username}
 * @param frontendUrl địa chỉ gốc của frontend để tạo liên kết trong email ({@code FRONTEND_URL}), không có {@code /}
 * ở cuối
 */
@Validated
@ConfigurationProperties("app.mail")
public record MailProperties(String host,
		@Min(value = 1, message = MailProperties.INVALID_PORT) @Max(value = 65535,
				message = MailProperties.INVALID_PORT) Integer port,
		String username, String password, String from, String frontendUrl) {

	static final String INVALID_PORT = "MAIL_PORT phải là số cổng từ 1 đến 65535";

	static final int DEFAULT_PORT = 587;

	static final String DEFAULT_FRONTEND_URL = "http://localhost:3000";

	public MailProperties {
		if (isPresent(host)) {
			List<String> missing = new ArrayList<>();
			if (!isPresent(username)) {
				missing.add("MAIL_USERNAME");
			}
			if (!isPresent(password)) {
				missing.add("MAIL_PASSWORD");
			}
			if (!missing.isEmpty()) {
				throw new IllegalArgumentException("Đã đặt MAIL_HOST nhưng chưa đặt biến môi trường "
						+ String.join(", ", missing) + "; để trống MAIL_HOST nếu không gửi email, xem README.md");
			}
		}
		from = isPresent(from) ? from : username;
		frontendUrl = isPresent(frontendUrl) ? frontendUrl.strip().replaceAll("/+$", "") : DEFAULT_FRONTEND_URL;
	}

	/** Có gửi email hay không. */
	public boolean enabled() {
		return isPresent(this.host);
	}

	int portOrDefault() {
		return (this.port != null) ? this.port : DEFAULT_PORT;
	}

	private static boolean isPresent(String value) {
		return value != null && !value.isBlank();
	}

	/** Không đưa mật khẩu vào log. */
	@Override
	public String toString() {
		return "MailProperties[host=" + this.host + ", port=" + this.port + ", username=" + this.username
				+ ", password=******, from=" + this.from + ", frontendUrl=" + this.frontendUrl + "]";
	}

}
