package com.teamwork.backend.common.mail;

import java.util.Optional;
import java.util.function.Supplier;

import com.teamwork.backend.config.MailConfig;
import com.teamwork.backend.config.MailProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * Hạ tầng gửi email dùng chung cho mọi phân hệ (#34, PA03 mục 3.2.5). Gửi ở luồng riêng, không gửi lại khi thất bại.
 * <p>
 * Gọi {@link #sendLater} sau khi giao dịch chính đã commit, ví dụ trong một
 * {@code @TransactionalEventListener(phase = AFTER_COMMIT)}, để giao dịch bị rollback thì không có email.
 */
@Service
public class EmailService {

	private static final Logger log = LoggerFactory.getLogger(EmailService.class);

	private final JavaMailSender mailSender;

	private final MailProperties mail;

	private final TaskExecutor executor;

	public EmailService(JavaMailSender mailSender, MailProperties mail,
			@Qualifier(MailConfig.MAIL_TASK_EXECUTOR) TaskExecutor executor) {
		this.mailSender = mailSender;
		this.mail = mail;
		this.executor = executor;
		if (!mail.enabled()) {
			log.info("Chưa đặt MAIL_HOST: tắt gửi email, các chức năng khác chạy bình thường");
		}
	}

	/**
	 * Soạn và gửi một email ở luồng riêng rồi trả về ngay. Không bao giờ ném lỗi ra nơi gọi: mọi lỗi được ghi log
	 * mức {@code WARN} kèm ba tham số đầu. Khi tắt gửi email thì không làm gì.
	 *
	 * @param eventType loại sự kiện, ví dụ {@code TASK_ASSIGNED}
	 * @param targetId id đối tượng của sự kiện (nhiệm vụ, cuộc họp, lời mời)
	 * @param recipientId id tài khoản người nhận
	 * @param composer soạn email, chạy ở luồng gửi; trả rỗng khi đối tượng không còn tồn tại, lúc đó không gửi
	 */
	public void sendLater(String eventType, Long targetId, Long recipientId,
			Supplier<Optional<EmailMessage>> composer) {
		if (!this.mail.enabled()) {
			return;
		}
		try {
			this.executor.execute(() -> composeAndSend(eventType, targetId, recipientId, composer));
		}
		catch (RuntimeException ex) {
			// Hàng đợi đầy hoặc backend đang tắt.
			logFailure(eventType, targetId, recipientId, ex);
		}
	}

	private void composeAndSend(String eventType, Long targetId, Long recipientId,
			Supplier<Optional<EmailMessage>> composer) {
		try {
			composer.get().ifPresent(this::send);
		}
		catch (RuntimeException ex) {
			logFailure(eventType, targetId, recipientId, ex);
		}
	}

	private void send(EmailMessage email) {
		SimpleMailMessage message = new SimpleMailMessage();
		message.setFrom(this.mail.from());
		message.setTo(email.to());
		message.setSubject(email.subject());
		message.setText(email.body());
		this.mailSender.send(message);
	}

	private static void logFailure(String eventType, Long targetId, Long recipientId, RuntimeException ex) {
		log.warn("Không gửi được email {} cho đối tượng {}, người nhận {}", eventType, targetId, recipientId, ex);
	}

}
