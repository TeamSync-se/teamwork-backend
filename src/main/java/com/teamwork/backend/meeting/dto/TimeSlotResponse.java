package com.teamwork.backend.meeting.dto;

import java.time.Instant;

import com.teamwork.backend.meeting.MeetingTimeSlot;

/**
 * Thông tin một khung giờ đề xuất trong chi tiết cuộc họp.
 */
public record TimeSlotResponse(Long id, Instant startTime, Instant endTime) {

	public static TimeSlotResponse from(MeetingTimeSlot slot) {
		return new TimeSlotResponse(slot.getId(), slot.getStartTime(), slot.getEndTime());
	}

}
