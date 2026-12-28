package com.teamwork.backend.notification.webpush;

import com.teamwork.backend.common.error.ErrorCode;
import org.springframework.http.HttpStatus;

enum WebPushErrorCode implements ErrorCode {

	PUSH_SUBSCRIPTION_CONFLICT(HttpStatus.CONFLICT, "Không thể đăng ký subscription này"),
	WEB_PUSH_DISABLED(HttpStatus.SERVICE_UNAVAILABLE, "Thông báo đẩy trên trình duyệt đang tắt");

	private final HttpStatus status;

	private final String message;

	WebPushErrorCode(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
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
		return this.message;
	}

}
