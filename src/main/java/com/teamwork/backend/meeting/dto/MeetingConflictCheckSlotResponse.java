package com.teamwork.backend.meeting.dto;

import java.time.Instant;
import java.util.List;

/**
 * Kết quả kiểm tra trùng lịch của một khung giờ dự kiến gửi lên ở API kiểm tra trước khi tạo (#40).
 */
public record MeetingConflictCheckSlotResponse(
		int slotIndex,
		Instant startTime,
		Instant endTime,
		boolean hasConflict,
		List<MeetingConflictItemResponse> conflicts) {

}
