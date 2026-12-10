package com.teamwork.backend.meeting.dto;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Thông tin tổng hợp bình chọn cho từng khung giờ đề xuất (#29), theo mục 7 của {@code docs/api/meetings.md}.
 */
public record MeetingVoteTimeSlotResponse(
		Long id,
		Instant startTime,
		Instant endTime,
		int voteCount,
		List<MeetingUserSummaryResponse> voters,
		@JsonProperty("isSuggested") boolean isSuggested) {

}
