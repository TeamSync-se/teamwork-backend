package com.teamwork.backend.notification;

import java.time.Clock;
import java.time.LocalDate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DeadlineReminderScheduler {

	private static final Logger log = LoggerFactory.getLogger(DeadlineReminderScheduler.class);

	private final NotificationRepository repository;

	private final NotificationService service;

	private final Clock clock;

	public DeadlineReminderScheduler(NotificationRepository repository, NotificationService service, Clock clock) {
		this.repository = repository;
		this.service = service;
		this.clock = clock;
	}

	/** Mỗi nhiệm vụ được kiểm tra lại dưới khóa và ghi trong giao dịch riêng. */
	@Scheduled(fixedDelayString = "${app.notifications.deadline-scan-delay:PT5M}",
			initialDelayString = "${app.notifications.deadline-scan-delay:PT5M}")
	public void scanDeadlines() {
		for (NotificationRepository.DeadlineTask task : this.repository.findDeadlineCandidates(LocalDate.now(this.clock))) {
			try {
				this.service.remindDeadline(task.id(), task.groupId());
			}
			catch (RuntimeException ex) {
				log.warn("Không nhắc được hạn nhiệm vụ {}", task.id(), ex);
			}
		}
	}
}
