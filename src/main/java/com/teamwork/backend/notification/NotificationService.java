package com.teamwork.backend.notification;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.meeting.MeetingRepository;
import com.teamwork.backend.notification.dto.NotificationResponse;
import com.teamwork.backend.notification.dto.ReadAllNotificationsResponse;
import com.teamwork.backend.task.Task;
import com.teamwork.backend.task.TaskRepository;
import com.teamwork.backend.task.TaskStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

	private final NotificationRepository repository;

	private final Clock clock;

	private final GroupAccessService groupAccessService;

	private final WorkGroupRepository groupRepository;

	private final TaskRepository taskRepository;

	private final MeetingRepository meetingRepository;

	private final ApplicationEventPublisher events;

	public NotificationService(NotificationRepository repository, Clock clock, GroupAccessService groupAccessService,
			WorkGroupRepository groupRepository, TaskRepository taskRepository, MeetingRepository meetingRepository,
			ApplicationEventPublisher events) {
		this.repository = repository;
		this.clock = clock;
		this.groupAccessService = groupAccessService;
		this.groupRepository = groupRepository;
		this.taskRepository = taskRepository;
		this.meetingRepository = meetingRepository;
		this.events = events;
	}

	@Transactional(readOnly = true)
	public PageResponse<NotificationResponse> list(Long userId, Boolean isRead, int page, int size) {
		long total = this.repository.countVisible(userId, isRead);
		long offset = (long) page * size;
		int totalPages = Math.toIntExact(Math.ceilDiv(total, size));
		if (offset > Integer.MAX_VALUE || offset >= total) {
			return new PageResponse<>(List.of(), page, size, total, totalPages);
		}
		List<NotificationResponse> items = this.repository.findVisible(userId, isRead, size, offset)
			.stream().map(Notification::toResponse).toList();
		return new PageResponse<>(items, page, size, total, totalPages);
	}

	@Transactional
	public NotificationResponse markRead(Long userId, Long notificationId) {
		return this.repository.markRead(userId, notificationId, this.clock.instant().truncatedTo(ChronoUnit.MICROS))
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy thông báo"))
			.toResponse();
	}

	@Transactional
	public ReadAllNotificationsResponse markAllRead(Long userId) {
		return new ReadAllNotificationsResponse(this.repository.markAllRead(userId,
				this.clock.instant().truncatedTo(ChronoUnit.MICROS)));
	}

	/** Gọi sau commit nghiệp vụ, dùng giao dịch mới để bản ghi thực sự được commit độc lập. */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void createNotifications(Long groupId, NotificationType type, NotificationTargetType targetType,
			Long targetId, String title, Collection<Long> recipientIds) {
		boolean sourceExists = targetType == NotificationTargetType.TASK
				? this.taskRepository.findByIdAndGroupId(targetId, groupId).isPresent()
				: this.meetingRepository.findByIdAndGroupId(targetId, groupId).isPresent();
		if (sourceExists) {
			persistNotifications(groupId, type, targetType, targetId, title, recipientIds);
		}
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void remindDeadline(Long taskId, Long groupId) {
		Task task = this.taskRepository.findByIdAndGroupIdForUpdate(taskId, groupId).orElse(null);
		LocalDate today = LocalDate.now(this.clock);
		if (task == null || task.getStatus() == TaskStatus.DONE || task.getDueDate().isBefore(today)
				|| task.getDueDate().isAfter(today.plusDays(1))) {
			return;
		}
		persistNotifications(groupId, NotificationType.TASK_DEADLINE_SOON, NotificationTargetType.TASK, taskId,
				task.getTitle(), Set.of(task.getAssigneeId()));
	}

	private void persistNotifications(Long groupId, NotificationType type, NotificationTargetType targetType,
			Long targetId, String title, Collection<Long> recipientIds) {
		Set<Long> recipients = this.groupAccessService.filterMemberIds(groupId, recipientIds);
		if (recipients.isEmpty()) {
			return;
		}
		WorkGroup group = this.groupRepository.findById(groupId).orElse(null);
		if (group == null) {
			return;
		}
		String content = contentFor(type, title, group.getName());
		for (Long recipientId : recipients) {
			this.repository.insert(recipientId, groupId, type, targetType, targetId, content,
					this.clock.instant().truncatedTo(ChronoUnit.MICROS))
				.ifPresent(notification -> this.events.publishEvent(new NotificationCreatedEvent(notification)));
		}
	}

	private static String contentFor(NotificationType type, String title, String groupName) {
		String action = switch (type) {
			case TASK_ASSIGNED -> "Bạn được giao nhiệm vụ";
			case TASK_UPDATED -> "Nhiệm vụ có cập nhật";
			case TASK_DEADLINE_SOON -> "Nhiệm vụ sắp đến hạn";
			case MEETING_INVITED -> "Bạn được mời bình chọn lịch họp";
			case MEETING_CONFIRMED -> "Lịch họp đã được chốt";
		};
		return action + " “" + title + "” trong nhóm “" + groupName + "”.";
	}
}
