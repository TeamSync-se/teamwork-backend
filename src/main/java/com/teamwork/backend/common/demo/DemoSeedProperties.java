package com.teamwork.backend.common.demo;

import java.util.stream.Collectors;

import com.teamwork.backend.auth.dto.RegisterRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình dữ liệu mẫu (#33), đọc từ {@code app.demo.seed.*}. Lớp này chỉ được nạp khi seed thật sự được bật (xem
 * {@link DemoSeedConfig}), nên cấu hình mặc định không yêu cầu {@code DEMO_PASSWORD}.
 * <p>
 * Mật khẩu theo đúng quy tắc của API đăng ký và được kiểm tra ngay lúc khởi động, trước khi ghi dữ liệu. Kiểm tra nằm
 * trong constructor vì Spring in giá trị bị từ chối ra log nếu dùng annotation (xem {@code ExternalServicesConfig}).
 *
 * @param password mật khẩu chung của các tài khoản mẫu ({@code DEMO_PASSWORD})
 */
@ConfigurationProperties("app.demo.seed")
public record DemoSeedProperties(String password) {

	static final String INVALID_PASSWORD = "Biến môi trường DEMO_PASSWORD không hợp lệ, xem docs/du-lieu-mau.md: ";

	public DemoSeedProperties {
		String error = passwordError(password);
		if (!error.isEmpty()) {
			throw new IllegalArgumentException(INVALID_PASSWORD + error);
		}
	}

	private static String passwordError(String password) {
		if (password == null || password.isEmpty()) {
			return "chưa đặt mật khẩu";
		}
		try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
			return factory.getValidator()
				.validateValue(RegisterRequest.class, "password", password)
				.stream()
				.map(ConstraintViolation::getMessage)
				.collect(Collectors.joining("; "));
		}
	}

	/** Không đưa mật khẩu vào log. */
	@Override
	public String toString() {
		return "DemoSeedProperties[password=******]";
	}

}
