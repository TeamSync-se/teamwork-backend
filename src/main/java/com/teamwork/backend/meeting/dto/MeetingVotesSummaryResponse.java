package com.teamwork.backend.meeting.dto;

import java.util.List;

import com.teamwork.backend.meeting.MeetingStatus;

/**
 * Kết quả tổng hợp bình chọn và gợi ý khung giờ họp (#29), theo mục 7 của {@code docs/api/meetings.md}.
 */
public record MeetingVotesSummaryResponse(
		Long meetingId,
		MeetingStatus status,
		int totalInvited,
		int totalVoted,
		List<Long> mySelectedSlotIds,
		List<MeetingVoteParticipantResponse> participants,
		List<MeetingVoteTimeSlotResponse> timeSlots) {

}
