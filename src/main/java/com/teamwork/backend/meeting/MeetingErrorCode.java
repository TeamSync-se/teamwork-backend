package com.teamwork.backend.meeting;

import com.teamwork.backend.common.error.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Mã lỗi riêng của phân hệ cuộc họp (#27, #28), khớp bảng mã lỗi trong {@code docs/api/meetings.md}.
 * Đổi tên hay xóa mã ở đây là đổi hợp đồng: phải sửa tài liệu trước.
 */
public enum MeetingErrorCode implements ErrorCode {

	INVALID_TIME_SLOT(HttpStatus.BAD_REQUEST, "Khung giờ họp không hợp lệ"),
	INVALID_PARTICIPANT(HttpStatus.BAD_REQUEST, "Có thành viên được mời không thuộc nhóm"),
	INVALID_SLOT_SELECTION(HttpStatus.BAD_REQUEST, "Khung giờ được chọn không thuộc cuộc họp này"),
	MEETING_ALREADY_CONFIRMED(HttpStatus.CONFLICT, "Cuộc họp đã chốt lịch, không thể thay đổi bình chọn");

	private final HttpStatus status;

	private final String defaultMessage;

	MeetingErrorCode(HttpStatus status, String defaultMessage) {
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
