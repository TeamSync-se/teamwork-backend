package com.teamwork.backend.meeting.port;

/**
 * Port tách phụ thuộc mềm sang phân hệ thông báo trong ứng dụng (#26).
 */
public interface MeetingNotificationPort {

	void notifyMeetingInvited(MeetingInvitedEvent event);

}
