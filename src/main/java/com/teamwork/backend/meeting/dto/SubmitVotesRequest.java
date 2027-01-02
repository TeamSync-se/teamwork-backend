package com.teamwork.backend.meeting.dto;

import java.util.List;

import com.teamwork.backend.common.json.StrictJsonDeserializers;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Dữ liệu bình chọn khung giờ họp (#28), theo mục 6 của {@code docs/api/meetings.md}.
 * Truyền danh sách rỗng {@code []} để hủy toàn bộ bình chọn của người gọi.
 */
public record SubmitVotesRequest(
		@Schema(description = "ID khung giờ của cuộc họp, không chứa null. Gửi [] để hủy toàn bộ phiếu.")
		@NotNull(message = "Danh sách khung giờ bình chọn không được để trống")
		@JsonDeserialize(contentUsing = StrictJsonDeserializers.StrictLongDeserializer.class)
		List<@NotNull(message = "ID khung giờ bình chọn không được để trống") Long> selectedSlotIds) {

}
