package com.teamwork.backend.task;

import com.teamwork.backend.notification.NotificationService;
import com.teamwork.backend.notification.NotificationTargetType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class TaskNotificationListener {

	private static final Logger log = LoggerFactory.getLogger(TaskNotificationListener.class);

	private final NotificationService notificationService;

	public TaskNotificationListener(NotificationService notificationService) {
		this.notificationService = notificationService;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onTaskChanged(TaskNotificationEvent event) {
		try {
			this.notificationService.createNotifications(event.groupId(), event.type(), NotificationTargetType.TASK,
					event.taskId(), event.title(), event.recipientIds());
		}
		catch (RuntimeException ex) {
			log.warn("Không lưu được thông báo cho nhiệm vụ {}", event.taskId(), ex);
		}
	}
}
