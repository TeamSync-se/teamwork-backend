package com.teamwork.backend.meeting.port;

import java.time.Instant;
import java.util.Set;

/**
 * Sự kiện phát ra sau khi giao dịch chốt lịch họp commit để gửi thông báo {@code MEETING_CONFIRMED} (#26).
 */
public record MeetingConfirmedEvent(
		Long meetingId,
		Long groupId,
		String title,
		Long confirmedSlotId,
		Instant confirmedStartTime,
		Instant confirmedEndTime,
		Long confirmedByUserId,
		String confirmedByFullName,
		Set<Long> recipientUserIds) {

}
