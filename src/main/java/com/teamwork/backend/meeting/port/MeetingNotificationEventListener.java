package com.teamwork.backend.meeting.port;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Lắng nghe sự kiện phân hệ cuộc họp sau khi giao dịch CSDL đã commit. Lỗi ở dịch vụ thông báo được ghi cảnh báo
 * và không làm hỏng thao tác nghiệp vụ, đúng hợp đồng mục 3 và mục 8 của {@code docs/api/meetings.md}.
 */
@Component
public class MeetingNotificationEventListener {

	private static final Logger log = LoggerFactory.getLogger(MeetingNotificationEventListener.class);

	private final MeetingNotificationPort notificationPort;

	public MeetingNotificationEventListener(MeetingNotificationPort notificationPort) {
		this.notificationPort = notificationPort;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onMeetingInvited(MeetingInvitedEvent event) {
		try {
			this.notificationPort.notifyMeetingInvited(event);
		}
		catch (RuntimeException ex) {
			log.warn("Không gửi được thông báo mời họp cho cuộc họp {}", event.meetingId(), ex);
		}
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onMeetingConfirmed(MeetingConfirmedEvent event) {
		try {
			this.notificationPort.notifyMeetingConfirmed(event);
		}
		catch (RuntimeException ex) {
			log.warn("Không gửi được thông báo chốt lịch cho cuộc họp {}", event.meetingId(), ex);
		}
	}

}
