package com.teamwork.backend.meeting.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Dữ liệu tạo cuộc họp và đề xuất khung giờ (#27), theo mục 3 của {@code docs/api/meetings.md}.
 */
public record CreateMeetingRequest(
		@NotBlank(message = "Tiêu đề cuộc họp không được để trống")
		@Size(max = 200, message = "Tiêu đề cuộc họp tối đa 200 ký tự")
		String title,

		@Size(max = 2000, message = "Mô tả cuộc họp tối đa 2000 ký tự")
		String description,

		@ExternalLink
		String externalLink,

		List<@NotNull(message = "ID thành viên được mời không được để trống") Long> invitedUserIds,

		@NotEmpty(message = "Phải đề xuất ít nhất 1 khung giờ họp")
		@Size(max = 20, message = "Tối đa 20 khung giờ đề xuất")
		List<@NotNull(message = "Khung giờ đề xuất không được để trống") @Valid TimeSlotRequest> timeSlots) {

	public CreateMeetingRequest {
		title = (title != null) ? title.strip() : null;
		description = normalizeOptional(description);
		externalLink = normalizeOptional(externalLink);
	}

	private static String normalizeOptional(String value) {
		if (value == null) {
			return null;
		}
		String stripped = value.strip();
		return stripped.isEmpty() ? null : stripped;
	}

}
