package com.teamwork.backend.config;

import java.net.URI;
import java.time.Duration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Cấu hình dịch vụ AI tóm tắt nội dung (Google AI Studio, #25), đọc từ các khóa {@code app.ai.*} trong
 * {@code application.properties}, lấy giá trị từ các biến môi trường {@code AI_*}.
 * <p>
 * {@code AI_API_KEY} và {@code AI_MODEL} bắt buộc theo quy ước ở {@link ExternalServicesConfig}: thiếu thì backend
 * dừng ngay khi khởi động. {@code AI_BASE_URL} và {@code AI_TIMEOUT} có giá trị mặc định trong
 * {@code application.properties}; test đổi chúng để trỏ sang máy chủ Gemini giả.
 *
 * @param apiKey API key của Google AI Studio ({@code AI_API_KEY})
 * @param model tên model dùng để tóm tắt, ví dụ {@code gemini-3.6-flash} ({@code AI_MODEL})
 * @param baseUrl địa chỉ gốc của Gemini API ({@code AI_BASE_URL})
 * @param timeout thời gian chờ tối đa khi kết nối và khi chờ Gemini trả lời ({@code AI_TIMEOUT}, ví dụ {@code 30s})
 */
@Validated
@ConfigurationProperties("app.ai")
public record AiProperties(
		@NotBlank(message = "Chưa đặt biến môi trường AI_API_KEY, xem README.md") String apiKey,
		@NotBlank(message = "Chưa đặt biến môi trường AI_MODEL, xem README.md") String model,
		@NotNull(message = "Chưa đặt biến môi trường AI_BASE_URL, xem README.md") URI baseUrl,
		@NotNull(message = "Chưa đặt biến môi trường AI_TIMEOUT, xem README.md") Duration timeout) {

	static final String INVALID_BASE_URL = "Biến môi trường AI_BASE_URL phải là địa chỉ http hoặc https đầy đủ";

	static final String INVALID_TIMEOUT = "Biến môi trường AI_TIMEOUT phải lớn hơn 0, ví dụ 30s";

	public AiProperties {
		if (baseUrl != null && (baseUrl.getHost() == null
				|| !("http".equals(baseUrl.getScheme()) || "https".equals(baseUrl.getScheme())))) {
			throw new IllegalArgumentException(INVALID_BASE_URL);
		}
		if (timeout != null && (timeout.isZero() || timeout.isNegative())) {
			throw new IllegalArgumentException(INVALID_TIMEOUT);
		}
	}

	/** Không đưa khóa vào log. */
	@Override
	public String toString() {
		return "AiProperties[apiKey=******, model=" + this.model + ", baseUrl=" + this.baseUrl + ", timeout="
				+ this.timeout + "]";
	}

}
