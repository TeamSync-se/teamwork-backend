package com.teamwork.backend.common.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.Optional;

import com.teamwork.backend.config.MailProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

@ExtendWith(OutputCaptureExtension.class)
class EmailServiceTests {

	private static final MailProperties ENABLED = new MailProperties("smtp.example.com", 587, "tai-khoan-smtp",
			"mat-khau-smtp", "nhom@example.com", null);

	private static final MailProperties DISABLED = new MailProperties("", null, "", "", "", null);

	private final JavaMailSender mailSender = mock();

	@Test
	void sendsPlainTextMessageToOneRecipient() {
		service(ENABLED, new SyncTaskExecutor()).sendLater("TASK_ASSIGNED", 1L, 2L,
				() -> Optional.of(new EmailMessage("an@example.com", "Tiêu đề", "Nội dung")));

		ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.captor();
		verify(this.mailSender).send(sent.capture());
		assertThat(sent.getValue().getFrom()).isEqualTo("nhom@example.com");
		assertThat(sent.getValue().getTo()).containsExactly("an@example.com");
		assertThat(sent.getValue().getSubject()).isEqualTo("Tiêu đề");
		assertThat(sent.getValue().getText()).isEqualTo("Nội dung");
	}

	@Test
	void disabledMailLogsInfoAtStartupAndSendsNothing(CapturedOutput output) {
		TaskExecutor executor = mock();

		service(DISABLED, executor).sendLater("TASK_ASSIGNED", 1L, 2L, () -> {
			throw new AssertionError("Không được soạn email khi đã tắt gửi email");
		});

		assertThat(output).contains("INFO").contains("Chưa đặt MAIL_HOST");
		verifyNoInteractions(executor, this.mailSender);
	}

	@Test
	void rejectedTaskIsLoggedAndNotThrown(CapturedOutput output) {
		TaskExecutor full = (task) -> {
			throw new TaskRejectedException("Hàng đợi đầy");
		};

		service(ENABLED, full).sendLater("TASK_ASSIGNED", 11L, 22L, Optional::empty);

		assertThat(output).contains("WARN")
			.contains("Không gửi được email TASK_ASSIGNED cho đối tượng 11, người nhận 22");
	}

	@Test
	void missingSourceSendsNothing() {
		service(ENABLED, new SyncTaskExecutor()).sendLater("TASK_ASSIGNED", 1L, 2L, Optional::empty);

		verifyNoInteractions(this.mailSender);
	}

	@Test
	void lineBreaksInSubjectCannotAddHeaders() {
		assertThat(new EmailMessage("an@example.com", "Họp\r\nBcc: la@example.com", "").subject())
			.isEqualTo("Họp Bcc: la@example.com");
	}

	private EmailService service(MailProperties properties, TaskExecutor executor) {
		return new EmailService(this.mailSender, properties, executor);
	}

}
