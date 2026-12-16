package com.teamwork.backend.ai;

import com.teamwork.backend.common.error.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Mã lỗi riêng của phân hệ AI tóm tắt, khớp bảng lỗi trong {@code docs/api/ai.md}. Đổi tên hay xóa mã ở đây là đổi
 * hợp đồng: phải sửa tài liệu trước.
 */
public enum AiErrorCode implements ErrorCode {

	/**
	 * Phạm vi được chọn có ít hơn 2 tin nhắn hoặc tổng độ dài nội dung dưới 50 ký tự (UC09 kịch bản 2a); backend từ
	 * chối mà không gọi dịch vụ AI.
	 */
	INSUFFICIENT_CONTENT(HttpStatus.BAD_REQUEST,
			"Nội dung trao đổi quá ngắn để tóm tắt. Hãy chọn nhiều tin nhắn hơn hoặc khoảng thời gian rộng hơn");

	private final HttpStatus status;

	private final String defaultMessage;

	AiErrorCode(HttpStatus status, String defaultMessage) {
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
