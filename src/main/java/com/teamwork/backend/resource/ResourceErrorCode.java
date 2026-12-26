package com.teamwork.backend.resource;

import com.teamwork.backend.common.error.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Mã lỗi riêng của phân hệ tài nguyên, khớp bảng lỗi trong {@code docs/api/resources.md}. Đổi tên hay xóa mã ở đây
 * là đổi hợp đồng: phải sửa tài liệu trước.
 */
public enum ResourceErrorCode implements ErrorCode {

	/** Định dạng tệp không hỗ trợ xem trước trực tiếp trên trình duyệt (#38). */
	PREVIEW_NOT_SUPPORTED(HttpStatus.BAD_REQUEST, "Chỉ xem trước được ảnh PNG, JPG và tệp PDF");

	private final HttpStatus status;

	private final String defaultMessage;

	ResourceErrorCode(HttpStatus status, String defaultMessage) {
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
