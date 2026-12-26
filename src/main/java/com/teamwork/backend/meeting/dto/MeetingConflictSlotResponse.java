package com.teamwork.backend.meeting.dto;

import java.time.Instant;
import java.util.List;

/**
 * Kết quả kiểm tra trùng lịch của một khung giờ thuộc cuộc họp hiện có (#40).
 */
public record MeetingConflictSlotResponse(
		Long slotId,
		Instant startTime,
		Instant endTime,
		boolean hasConflict,
		List<MeetingConflictItemResponse> conflicts) {

}
