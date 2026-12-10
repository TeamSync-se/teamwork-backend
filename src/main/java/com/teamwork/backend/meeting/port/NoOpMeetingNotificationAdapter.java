package com.teamwork.backend.meeting.port;

import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

/**
 * Bean dự phòng không thao tác (no-op) trong lúc chờ issue #26 merge.
 */
@Component
@Fallback
public class NoOpMeetingNotificationAdapter implements MeetingNotificationPort {

	@Override
	public void notifyMeetingInvited(MeetingInvitedEvent event) {
	}

	@Override
	public void notifyMeetingConfirmed(MeetingConfirmedEvent event) {
	}

}
