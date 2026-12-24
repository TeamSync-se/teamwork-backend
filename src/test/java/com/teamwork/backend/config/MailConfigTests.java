package com.teamwork.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;

import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMailMessage;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class MailConfigTests {

	private final JavaMailSenderImpl sender = (JavaMailSenderImpl) new MailConfig().javaMailSender(
			new MailProperties("smtp.example.com", 2525, "tai-khoan", "mat-khau", "nhom@example.com", null));

	@Test
	void smtpRequiresStartTlsAndHasTimeouts() {
		assertThat(this.sender.getHost()).isEqualTo("smtp.example.com");
		assertThat(this.sender.getPort()).isEqualTo(2525);
		assertThat(this.sender.getUsername()).isEqualTo("tai-khoan");
		assertThat(this.sender.getPassword()).isEqualTo("mat-khau");
		assertThat(this.sender.getJavaMailProperties()).containsEntry("mail.smtp.auth", "true")
			.containsEntry("mail.smtp.starttls.enable", "true")
			.containsEntry("mail.smtp.starttls.required", "true")
			.containsEntry("mail.smtp.connectiontimeout", "10000")
			.containsEntry("mail.smtp.timeout", "10000")
			.containsEntry("mail.smtp.writetimeout", "10000");
	}

	/** Đổi sang MIME đúng như {@link JavaMailSenderImpl} làm khi gửi {@link SimpleMailMessage}. */
	@Test
	void messageIsUtf8PlainText() throws Exception {
		SimpleMailMessage message = new SimpleMailMessage();
		message.setTo("an@example.com");
		message.setSubject("Nhiệm vụ sắp đến hạn");
		message.setText("Nội dung tiếng Việt");
		MimeMailMessage mime = new MimeMailMessage(this.sender.createMimeMessage());
		message.copyTo(mime);
		MimeMessage result = mime.getMimeMessage();
		result.saveChanges();

		assertThat(result.getContentType()).isEqualToIgnoringCase("text/plain; charset=UTF-8");
		assertThat(result.getSubject()).isEqualTo("Nhiệm vụ sắp đến hạn");
		assertThat(result.getContent()).isEqualTo("Nội dung tiếng Việt");
	}

	@Test
	void shutdownFinishesQueuedEmails() {
		ThreadPoolTaskExecutor executor = new MailConfig().mailTaskExecutor();
		executor.initialize();
		AtomicInteger finished = new AtomicInteger();
		for (int i = 0; i < 6; i++) {
			executor.execute(() -> {
				try {
					Thread.sleep(50);
					finished.incrementAndGet();
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
			});
		}

		executor.shutdown();

		assertThat(finished).hasValue(6);
	}

}
