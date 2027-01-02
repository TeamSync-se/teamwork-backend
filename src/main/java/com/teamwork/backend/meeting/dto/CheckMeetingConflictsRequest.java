package com.teamwork.backend.meeting.dto;

import java.util.List;

import com.teamwork.backend.common.json.StrictJsonDeserializers;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Dữ liệu kiểm tra cảnh báo trùng lịch cho các khung giờ dự kiến trước khi tạo cuộc họp (#40), theo mục 9 của
 * {@code docs/api/meetings.md}.
 */
public record CheckMeetingConflictsRequest(
		@Schema(types = { "array", "null" },
				description = "Chỉ nhận ID thành viên nhóm; bỏ qua, null hoặc [] đều hợp lệ. ID trùng được gộp và luôn bổ sung người gọi từ JWT.")
		@JsonDeserialize(contentUsing = StrictJsonDeserializers.StrictLongDeserializer.class)
		List<@NotNull(message = "ID thành viên được mời không được để trống") Long> invitedUserIds,

		@NotEmpty(message = "Phải cung cấp ít nhất 1 khung giờ cần kiểm tra")
		@Size(max = 20, message = "Tối đa 20 khung giờ cần kiểm tra")
		List<@NotNull(message = "Khung giờ cần kiểm tra không được để trống") @Valid TimeSlotRequest> timeSlots) {

}
