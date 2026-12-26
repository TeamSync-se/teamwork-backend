package com.teamwork.backend.meeting.dto;

import java.util.List;

/**
 * Kết quả kiểm tra cảnh báo trùng lịch cho các khung giờ dự kiến trước khi tạo cuộc họp (#40).
 */
public record MeetingConflictCheckResponse(
		boolean hasConflicts,
		List<MeetingConflictCheckSlotResponse> timeSlots) {

}
