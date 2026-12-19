package com.teamwork.backend.notification.dto;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.teamwork.backend.notification.NotificationTargetType;
import com.teamwork.backend.notification.NotificationType;

public record NotificationResponse(
		Long id,
		Long groupId,
		NotificationType type,
		NotificationTargetType targetType,
		Long targetId,
		String content,
		@JsonProperty("isRead") boolean isRead,
		@JsonFormat(shape = JsonFormat.Shape.STRING) Instant readAt,
		@JsonFormat(shape = JsonFormat.Shape.STRING) Instant createdAt) {
}
