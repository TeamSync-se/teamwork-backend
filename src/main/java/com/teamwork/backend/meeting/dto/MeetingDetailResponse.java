package com.teamwork.backend.meeting.dto;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.teamwork.backend.meeting.MeetingStatus;

/**
 * Chi tiết cuộc họp dùng chung cho tạo cuộc họp (#27), xem chi tiết (#31) và chốt lịch (#30).
 */
public record MeetingDetailResponse(
		Long id,
		Long groupId,
		String title,
		String description,
		String externalLink,
		MeetingStatus status,
		Long confirmedSlotId,
		Instant confirmedStartTime,
		Instant confirmedEndTime,
		MeetingUserSummaryResponse creator,
		@JsonProperty("isInvited") boolean isInvited,
		int totalInvited,
		List<MeetingUserSummaryResponse> participants,
		List<TimeSlotResponse> timeSlots,
		Instant createdAt,
		Instant updatedAt) {

}
