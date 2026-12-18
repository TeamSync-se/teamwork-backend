package com.teamwork.backend.notification;

import java.time.Instant;

import com.teamwork.backend.notification.dto.NotificationResponse;

/** Bản ghi thông báo bất biến đọc từ CSDL, giữ recipientId ở phía backend. */
public record Notification(
		Long id,
		Long recipientId,
		Long groupId,
		NotificationType type,
		NotificationTargetType targetType,
		Long targetId,
		String content,
		boolean isRead,
		Instant readAt,
		Instant createdAt) {

	public NotificationResponse toResponse() {
		return new NotificationResponse(id, groupId, type, targetType, targetId, content, isRead, readAt, createdAt);
	}
}
