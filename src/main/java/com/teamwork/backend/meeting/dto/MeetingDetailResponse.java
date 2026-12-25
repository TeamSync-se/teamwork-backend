package com.teamwork.backend.meeting.dto;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import com.teamwork.backend.meeting.MeetingStatus;

/**
 * Chi tiết cuộc họp dùng chung cho tạo cuộc họp (#27), xem chi tiết (#31) và chốt lịch (#30).
 */
public record MeetingDetailResponse(
		Long id,
		Long groupId,
		String title,
		@Schema(types = { "string", "null" }) String description,
		@Schema(types = { "string", "null" }) String externalLink,
		MeetingStatus status,
		@Schema(types = { "integer", "null" }, format = "int64") Long confirmedSlotId,
		@Schema(types = { "string", "null" }, format = "date-time") Instant confirmedStartTime,
		@Schema(types = { "string", "null" }, format = "date-time") Instant confirmedEndTime,
		MeetingUserSummaryResponse creator,
		@JsonProperty("isInvited") boolean isInvited,
		int totalInvited,
		List<MeetingUserSummaryResponse> participants,
		List<TimeSlotResponse> timeSlots,
		Instant createdAt,
		Instant updatedAt) {

}
