package com.teamwork.backend.meeting.dto;

import java.util.List;

import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Dữ liệu bình chọn khung giờ họp (#28), theo mục 6 của {@code docs/api/meetings.md}.
 * Truyền danh sách rỗng {@code []} để hủy toàn bộ bình chọn của người gọi.
 */
public record SubmitVotesRequest(
		@NotNull(message = "Danh sách khung giờ bình chọn không được để trống")
		@JsonDeserialize(contentUsing = StrictLongDeserializer.class)
		List<@NotNull(message = "ID khung giờ bình chọn không được để trống") Long> selectedSlotIds) {

}
