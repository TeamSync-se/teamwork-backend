package com.teamwork.backend.notification;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

import com.teamwork.backend.common.mail.EmailMessage;
import com.teamwork.backend.config.MailProperties;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.meeting.Meeting;
import com.teamwork.backend.meeting.MeetingRepository;
import com.teamwork.backend.meeting.MeetingTimeSlot;
import com.teamwork.backend.meeting.MeetingTimeSlotRepository;
import com.teamwork.backend.task.Task;
import com.teamwork.backend.task.TaskRepository;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Soạn email cho thông báo nhiệm vụ và lịch họp, lấy dữ liệu và địa chỉ người nhận tại thời điểm gửi. */
@Component
public class NotificationEmailComposer {

	private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

	private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy")
		.withZone(VIETNAM_ZONE);

	private final UserRepository userRepository;

	private final WorkGroupRepository groupRepository;

	private final TaskRepository taskRepository;

	private final MeetingRepository meetingRepository;

	private final MeetingTimeSlotRepository timeSlotRepository;

	private final MailProperties mail;

	public NotificationEmailComposer(UserRepository userRepository, WorkGroupRepository groupRepository,
			TaskRepository taskRepository, MeetingRepository meetingRepository,
			MeetingTimeSlotRepository timeSlotRepository, MailProperties mail) {
		this.userRepository = userRepository;
		this.groupRepository = groupRepository;
		this.taskRepository = taskRepository;
		this.meetingRepository = meetingRepository;
		this.timeSlotRepository = timeSlotRepository;
		this.mail = mail;
	}

	/** @return rỗng khi người nhận, nhóm, nhiệm vụ hoặc cuộc họp không còn tồn tại */
	@Transactional(readOnly = true)
	public Optional<EmailMessage> compose(Notification notification) {
		User recipient = this.userRepository.findById(notification.recipientId()).orElse(null);
		WorkGroup group = this.groupRepository.findById(notification.groupId()).orElse(null);
		if (recipient == null || group == null) {
			return Optional.empty();
		}
		return switch (notification.type()) {
			case TASK_ASSIGNED -> findTask(notification)
				.map((task) -> taskEmail(recipient, group, task, "Bạn được giao nhiệm vụ"));
			case TASK_DEADLINE_SOON -> findTask(notification)
				.map((task) -> taskEmail(recipient, group, task, "Nhiệm vụ sắp đến hạn"));
			case MEETING_CONFIRMED -> this.meetingRepository
				.findByIdAndGroupId(notification.targetId(), notification.groupId())
				.flatMap((meeting) -> this.timeSlotRepository.findById(meeting.getConfirmedSlotId())
					.map((slot) -> meetingEmail(recipient, group, meeting, slot)));
			case TASK_UPDATED, MEETING_INVITED ->
				throw new IllegalArgumentException("Loại thông báo không gửi email: " + notification.type());
		};
	}

	private Optional<Task> findTask(Notification notification) {
		return this.taskRepository.findByIdAndGroupId(notification.targetId(), notification.groupId());
	}

	private EmailMessage taskEmail(User recipient, WorkGroup group, Task task, String headline) {
		String body = """
				Xin chào %s,

				%s trong nhóm “%s”.

				Nhiệm vụ: %s
				Hạn hoàn thành: %s

				Xem nhiệm vụ: %s/groups/%d/tasks/%d
				""".formatted(recipient.getFullName(), headline, group.getName(), task.getTitle(),
				DATE.format(task.getDueDate()), this.mail.frontendUrl(), group.getId(), task.getId());
		return new EmailMessage(recipient.getEmail(), "[TeamSync] " + headline + ": " + task.getTitle(), body);
	}

	private EmailMessage meetingEmail(User recipient, WorkGroup group, Meeting meeting, MeetingTimeSlot slot) {
		String externalLink = (meeting.getExternalLink() != null) ? "Liên kết họp: " + meeting.getExternalLink() + "\n"
				: "";
		String body = """
				Xin chào %s,

				Lịch họp trong nhóm “%s” đã được chốt.

				Cuộc họp: %s
				Bắt đầu: %s
				Kết thúc: %s
				%s
				Xem cuộc họp: %s/groups/%d/meetings/%d
				""".formatted(recipient.getFullName(), group.getName(), meeting.getTitle(),
				vietnamTime(slot.getStartTime()), vietnamTime(slot.getEndTime()), externalLink,
				this.mail.frontendUrl(), group.getId(), meeting.getId());
		return new EmailMessage(recipient.getEmail(), "[TeamSync] Lịch họp đã được chốt: " + meeting.getTitle(), body);
	}

	private static String vietnamTime(Instant time) {
		return DATE_TIME.format(time) + " (GMT+7)";
	}

}
