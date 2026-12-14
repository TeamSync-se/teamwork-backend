package com.teamwork.backend.dashboard.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonFormat;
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
		Instant confirmedStartTime,
		@JsonFormat(shape = JsonFormat.Shape.STRING)
		Instant confirmedEndTime,
		String externalLink,
		boolean hasMyVote,
		@JsonFormat(shape = JsonFormat.Shape.STRING)
		Instant createdAt) {

}
