package com.teamwork.backend.dashboard.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import com.teamwork.backend.meeting.MeetingStatus;

/**
 * Thông tin một cuộc họp sắp tới hoặc đang bình chọn trên Dashboard cá nhân (#32), theo
 * {@code docs/api/dashboard.md}.
 */
public record DashboardMeetingResponse(
		Long id,
		Long groupId,
		String groupName,
		String title,
		MeetingStatus status,
		@JsonFormat(shape = JsonFormat.Shape.STRING)
		@Schema(types = { "string", "null" }, format = "date-time") Instant confirmedStartTime,
		@JsonFormat(shape = JsonFormat.Shape.STRING)
		@Schema(types = { "string", "null" }, format = "date-time") Instant confirmedEndTime,
		@Schema(types = { "string", "null" }) String externalLink,
		boolean hasMyVote) {

}
