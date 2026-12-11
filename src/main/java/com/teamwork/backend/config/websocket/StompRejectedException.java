package com.teamwork.backend.config.websocket;

import com.teamwork.backend.common.error.ErrorCode;

/**
 * Ngoại lệ ném ra trong {@link StompInboundInterceptor} khi khung STOMP từ client vi phạm xác thực, quyền nhóm hoặc
 * hợp đồng đích. {@link StompErrorHandler} bắt ngoại lệ này để dựng khung {@code ERROR} trả về đúng mã lỗi và thông
 * điệp tiếng Việt.
 */
public class StompRejectedException extends RuntimeException {

	private final ErrorCode code;

	public StompRejectedException(ErrorCode code, String message) {
		super(message);
		this.code = code;
	}

	public StompRejectedException(ErrorCode code, String message, Throwable cause) {
		super(message, cause);
		this.code = code;
	}

	public ErrorCode getCode() {
		return this.code;
	}

}
