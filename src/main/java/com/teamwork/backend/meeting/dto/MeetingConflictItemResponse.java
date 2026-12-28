package com.teamwork.backend.meeting.dto;

import java.time.Instant;

/**
 * Một cảnh báo trùng lịch của một thành viên với một cuộc họp {@code CONFIRMED} khác cùng nhóm (#40).
 */
public record MeetingConflictItemResponse(
		MeetingUserSummaryResponse user,
		Long conflictingMeetingId,
		String conflictingMeetingTitle,
		Instant confirmedStartTime,
		Instant confirmedEndTime) {

}
