package com.teamwork.backend.notification;

import com.teamwork.backend.meeting.port.MeetingConfirmedEvent;
import com.teamwork.backend.meeting.port.MeetingInvitedEvent;
import com.teamwork.backend.meeting.port.MeetingNotificationPort;
import org.springframework.stereotype.Component;

/** Nối hai sự kiện cuộc họp đã có vào dịch vụ thông báo chung của #26. */
@Component
public class MeetingNotificationAdapter implements MeetingNotificationPort {

	private final NotificationService service;

	public MeetingNotificationAdapter(NotificationService service) {
		this.service = service;
	}

	@Override
	public void notifyMeetingInvited(MeetingInvitedEvent event) {
		this.service.createNotifications(event.groupId(), NotificationType.MEETING_INVITED,
				NotificationTargetType.MEETING, event.meetingId(), event.title(), event.recipientUserIds());
	}

	@Override
	public void notifyMeetingConfirmed(MeetingConfirmedEvent event) {
		this.service.createNotifications(event.groupId(), NotificationType.MEETING_CONFIRMED,
				NotificationTargetType.MEETING, event.meetingId(), event.title(), event.recipientUserIds());
	}
}
