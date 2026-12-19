package com.teamwork.backend.notification;

import com.teamwork.backend.common.access.GroupAccessService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class NotificationBroadcastListener {

	private static final Logger log = LoggerFactory.getLogger(NotificationBroadcastListener.class);

	private final SimpMessagingTemplate messagingTemplate;

	private final GroupAccessService groupAccessService;

	public NotificationBroadcastListener(SimpMessagingTemplate messagingTemplate, GroupAccessService groupAccessService) {
		this.messagingTemplate = messagingTemplate;
		this.groupAccessService = groupAccessService;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onNotificationCreated(NotificationCreatedEvent event) {
		Notification notification = event.notification();
		try {
			// Kênh cá nhân không đi qua guard /topic/groups của StompOutboundInterceptor.
			if (this.groupAccessService.isMember(notification.groupId(), notification.recipientId())) {
				this.messagingTemplate.convertAndSendToUser(notification.recipientId().toString(),
						"/queue/notifications", notification.toResponse());
			}
		}
		catch (RuntimeException ex) {
			log.warn("Không phát được thông báo {} qua STOMP", notification.id(), ex);
		}
	}
}
