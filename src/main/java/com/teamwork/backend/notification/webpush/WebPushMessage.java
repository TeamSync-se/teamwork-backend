package com.teamwork.backend.notification.webpush;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.teamwork.backend.notification.Notification;
import com.teamwork.backend.notification.NotificationTargetType;
import com.teamwork.backend.notification.NotificationType;

record WebPushMessage(long id, long groupId, NotificationType type, NotificationTargetType targetType,
		long targetId, String content, @JsonFormat(shape = JsonFormat.Shape.STRING) Instant createdAt) {

	static WebPushMessage of(Notification notification) {
		return new WebPushMessage(notification.id(), notification.groupId(), notification.type(),
				notification.targetType(), notification.targetId(), notification.content(), notification.createdAt());
	}

}
