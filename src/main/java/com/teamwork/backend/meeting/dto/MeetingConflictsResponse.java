package com.teamwork.backend.meeting.dto;

import java.util.List;

import com.teamwork.backend.meeting.MeetingStatus;

/**
 * Kết quả kiểm tra cảnh báo trùng lịch của một cuộc họp hiện có (#40).
 */
public record MeetingConflictsResponse(
		Long meetingId,
		MeetingStatus status,
		boolean hasConflicts,
		List<MeetingConflictSlotResponse> timeSlots) {

}
