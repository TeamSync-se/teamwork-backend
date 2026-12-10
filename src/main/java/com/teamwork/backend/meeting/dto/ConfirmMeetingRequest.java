package com.teamwork.backend.meeting.dto;

import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Dữ liệu chốt lịch họp chính thức (#30), theo mục 8 của {@code docs/api/meetings.md}.
 * <p>
 * Không đổi chuỗi rỗng {@code ""} thành {@code null} tại đây để phân biệt {@code null} (giữ nguyên liên kết cũ)
 * với chuỗi rỗng/chỉ khoảng trắng (xóa liên kết hiện có thành {@code null}).
 */
public record ConfirmMeetingRequest(
		@NotNull(message = "Khung giờ chính thức không được để trống")
		@JsonDeserialize(using = StrictLongDeserializer.class)
		Long confirmedSlotId,

		@ExternalLink
		@JsonDeserialize(using = StrictStringDeserializer.class)
		String externalLink) {

	public ConfirmMeetingRequest {
		externalLink = (externalLink != null) ? externalLink.strip() : null;
	}

}
