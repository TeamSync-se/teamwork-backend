package com.teamwork.backend.task;

import java.util.LinkedHashSet;
import java.util.Set;

import com.teamwork.backend.notification.NotificationType;

/** Snapshot của đúng lần thay đổi nhiệm vụ, không mang theo entity có thể tiếp tục bị sửa. */
public record TaskNotificationEvent(Long taskId, Long groupId, String title,
		NotificationType type, Set<Long> recipientIds) {

	public TaskNotificationEvent {
		recipientIds = Set.copyOf(recipientIds);
	}

	public static TaskNotificationEvent assigned(Task task, Long actorId) {
		Set<Long> recipients = task.getAssigneeId().equals(actorId) ? Set.of() : Set.of(task.getAssigneeId());
		return new TaskNotificationEvent(task.getId(), task.getGroupId(), task.getTitle(),
				NotificationType.TASK_ASSIGNED, recipients);
	}

	public static TaskNotificationEvent updated(Task task, Long actorId) {
		Set<Long> recipients = new LinkedHashSet<>();
		if (!task.getAssigneeId().equals(actorId)) {
			recipients.add(task.getAssigneeId());
		}
		if (!task.getCreatorId().equals(actorId)) {
			recipients.add(task.getCreatorId());
		}
		return new TaskNotificationEvent(task.getId(), task.getGroupId(), task.getTitle(),
				NotificationType.TASK_UPDATED, recipients);
	}
}
