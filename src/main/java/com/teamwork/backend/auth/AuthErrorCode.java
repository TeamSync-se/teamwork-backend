package com.teamwork.backend.auth;

import com.teamwork.backend.common.error.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Mã lỗi riêng của phân hệ tài khoản, khớp bảng lỗi trong {@code docs/api/auth.md}. Đổi tên hay xóa mã ở đây
 * là đổi hợp đồng: phải sửa tài liệu trước.
 */
public enum AuthErrorCode implements ErrorCode {

	EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT, "Email đã được sử dụng"),

	/** Sai email và sai mật khẩu dùng chung mã và thông điệp, để không lộ email nào đã có tài khoản. */
	INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Email hoặc mật khẩu không chính xác"),

	/** Dùng chung cho mọi lý do token đặt lại không dùng được, kể cả tài khoản không còn, để không lộ lý do cụ thể. */
	INVALID_RESET_TOKEN(HttpStatus.BAD_REQUEST, "Liên kết đặt lại mật khẩu không hợp lệ hoặc đã hết hạn");

	private final HttpStatus status;

	private final String defaultMessage;

	AuthErrorCode(HttpStatus status, String defaultMessage) {
		this.status = status;
		this.defaultMessage = defaultMessage;
	}

	@Override
	public String code() {
		return name();
	}

	@Override
	public HttpStatus status() {
		return this.status;
	}

	@Override
	public String defaultMessage() {
		return this.defaultMessage;
	}

}
