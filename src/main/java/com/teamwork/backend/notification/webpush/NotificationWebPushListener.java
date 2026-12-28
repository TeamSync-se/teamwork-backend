package com.teamwork.backend.notification.webpush;

import java.time.Clock;
import java.util.List;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.notification.Notification;
import com.teamwork.backend.notification.NotificationCreatedEvent;
import com.teamwork.backend.notification.webpush.WebPushSubscriptionRepository.SubscriptionVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@ConditionalOnProperty(name = "app.web-push.enabled", havingValue = "true")
class NotificationWebPushListener {

	private static final Logger log = LoggerFactory.getLogger(NotificationWebPushListener.class);

	private final WebPushSettings settings;

	private final WebPushSubscriptionRepository subscriptions;

	private final GroupAccessService groupAccess;

	private final WebPushEndpointPolicy endpoints;

	private final WebPushSender sender;

	private final Clock clock;

	private final TaskExecutor executor;

	NotificationWebPushListener(WebPushSettings settings, WebPushSubscriptionRepository subscriptions,
			GroupAccessService groupAccess, WebPushEndpointPolicy endpoints, WebPushSender sender, Clock clock,
			@Qualifier(WebPushConfiguration.EXECUTOR) TaskExecutor executor) {
		this.settings = settings;
		this.subscriptions = subscriptions;
		this.groupAccess = groupAccess;
		this.endpoints = endpoints;
		this.sender = sender;
		this.clock = clock;
		this.executor = executor;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onNotificationCreated(NotificationCreatedEvent event) {
		if (!this.settings.enabled()) {
			return;
		}
		Notification notification = event.notification();
		try {
			// Chụp ID/phiên bản bằng một truy vấn chỉ đọc sau commit, như luồng phát STOMP.
			List<SubscriptionVersion> versions = this.subscriptions.activeVersions(
					notification.recipientId(), this.clock.instant());
			WebPushMessage message = WebPushMessage.of(notification);
			for (SubscriptionVersion version : versions) {
				this.executor.execute(() -> deliver(notification.recipientId(), version, message));
			}
		}
		catch (RuntimeException ex) {
			log.warn("Không thể xếp thêm việc Web Push cho thông báo {} ({})",
					notification.id(), ex.getClass().getSimpleName());
		}
	}

	private void deliver(long userId, SubscriptionVersion version, WebPushMessage message) {
		if (!this.settings.enabled()) {
			return;
		}
		try {
			var delivery = this.subscriptions.findCurrent(userId, version, this.clock.instant());
			if (delivery.isEmpty() || !this.groupAccess.isMember(message.groupId(), userId)) {
				return;
			}
			var subscription = delivery.get();
			var endpoint = this.endpoints.parse(subscription.endpoint());
			int status = this.sender.send(endpoint, subscription, message);
			if (endpoint.isExpired(status)) {
				this.subscriptions.removeIfCurrent(userId, version);
			}
			else if (status < 200 || status >= 300) {
				log.warn("Dịch vụ Web Push trả HTTP {} cho thông báo {}, đăng ký {}", status, message.id(), version.id());
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
		catch (Exception ex) {
			// Lỗi HTTP/SQL có thể chứa URL, khóa hoặc nội dung bên ngoài.
			log.warn("Không gửi được Web Push cho thông báo {}, đăng ký {} ({})",
					message.id(), version.id(), ex.getClass().getSimpleName());
		}
	}

}
