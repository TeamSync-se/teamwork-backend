package com.teamwork.backend.notification;

import com.teamwork.backend.common.mail.EmailService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Gửi email theo thông báo đã lưu (#34). Người nhận và việc chống trùng do {@link NotificationService} quyết định,
 * không tính lại ở đây.
 */
@Component
public class NotificationEmailListener {

	private final EmailService emailService;

	private final NotificationEmailComposer composer;

	public NotificationEmailListener(EmailService emailService, NotificationEmailComposer composer) {
		this.emailService = emailService;
		this.composer = composer;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onNotificationCreated(NotificationCreatedEvent event) {
		Notification notification = event.notification();
		if (hasEmail(notification.type())) {
			this.emailService.sendLater(notification.type().name(), notification.targetId(),
					notification.recipientId(), () -> this.composer.compose(notification));
		}
	}

	/** Hai loại còn lại chỉ có thông báo trong ứng dụng, để không gửi quá nhiều email. */
	private static boolean hasEmail(NotificationType type) {
		return switch (type) {
			case TASK_ASSIGNED, TASK_DEADLINE_SOON, MEETING_CONFIRMED -> true;
			case TASK_UPDATED, MEETING_INVITED -> false;
		};
	}

}
