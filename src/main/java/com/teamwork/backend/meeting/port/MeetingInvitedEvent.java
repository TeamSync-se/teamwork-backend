package com.teamwork.backend.meeting.port;

import java.util.Set;

/**
 * Sự kiện phát ra sau khi giao dịch tạo cuộc họp commit để gửi thông báo {@code MEETING_INVITED} (#26).
 */
public record MeetingInvitedEvent(
		Long meetingId,
		Long groupId,
		String title,
		Long creatorId,
		Set<Long> recipientUserIds) {

}
