package com.teamwork.backend.meeting.dto;

import java.time.OffsetDateTime;

import com.teamwork.backend.common.json.IsoOffsetDateTimeDeserializer;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Một khung giờ đề xuất gửi lên khi tạo cuộc họp (#27).
 */
public record TimeSlotRequest(
		@NotNull(message = "Thời gian bắt đầu không được để trống")
		@JsonDeserialize(using = IsoOffsetDateTimeDeserializer.class)
		OffsetDateTime startTime,

		@NotNull(message = "Thời gian kết thúc không được để trống")
		@JsonDeserialize(using = IsoOffsetDateTimeDeserializer.class)
		OffsetDateTime endTime) {

}
