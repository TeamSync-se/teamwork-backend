package com.teamwork.backend.meeting.dto;

import java.time.OffsetDateTime;

import com.teamwork.backend.common.json.IsoOffsetDateTimeDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Một khung giờ đề xuất gửi lên khi tạo cuộc họp (#27).
 */
public record TimeSlotRequest(
		@Schema(description = "ISO 8601 có múi giờ hoặc offset; phải nằm trong tương lai.")
		@NotNull(message = "Thời gian bắt đầu không được để trống")
		@JsonDeserialize(using = IsoOffsetDateTimeDeserializer.class)
		OffsetDateTime startTime,

		@Schema(description = "ISO 8601 có múi giờ hoặc offset; phải sau startTime.")
		@NotNull(message = "Thời gian kết thúc không được để trống")
		@JsonDeserialize(using = IsoOffsetDateTimeDeserializer.class)
		OffsetDateTime endTime) {

}
