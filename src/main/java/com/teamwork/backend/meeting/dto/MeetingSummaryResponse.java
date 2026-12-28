package com.teamwork.backend.meeting.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import com.teamwork.backend.meeting.MeetingStatus;

/**
 * Tóm tắt một cuộc họp trong danh sách phân trang ({@code GET /api/groups/{groupId}/meetings}, #31), gồm đủ 15
 * trường theo mục 4 của {@code docs/api/meetings.md}.
 */
public record MeetingSummaryResponse(
		Long id,
		Long groupId,
		String title,
		@Schema(types = { "string", "null" }) String description,
		MeetingStatus status,
		@Schema(types = { "string", "null" }) String externalLink,
		@Schema(types = { "string", "null" }, format = "date-time") Instant confirmedStartTime,
		@Schema(types = { "string", "null" }, format = "date-time") Instant confirmedEndTime,
		MeetingUserSummaryResponse creator,
		int totalInvited,
		int totalVoted,
		boolean hasMyVote,
		int slotCount,
		@JsonProperty("isInvited") boolean isInvited,
		Instant createdAt) {

}
