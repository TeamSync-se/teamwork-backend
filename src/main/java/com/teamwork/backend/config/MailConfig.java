package com.teamwork.backend.config;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Properties;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** Kết nối SMTP và luồng gửi email riêng (#34, PA03 mục 3.2.5). */
@Configuration(proxyBeanMethods = false)
public class MailConfig {

	public static final String MAIL_TASK_EXECUTOR = "mailTaskExecutor";

	private static final String TIMEOUT_MILLIS = String.valueOf(Duration.ofSeconds(10).toMillis());

	@Bean
	JavaMailSender javaMailSender(MailProperties mail) {
		JavaMailSenderImpl sender = new JavaMailSenderImpl();
		sender.setHost(mail.host());
		sender.setPort(mail.portOrDefault());
		sender.setUsername(mail.username());
		sender.setPassword(mail.password());
		sender.setDefaultEncoding(StandardCharsets.UTF_8.name());
		Properties smtp = sender.getJavaMailProperties();
		smtp.setProperty("mail.smtp.auth", "true");
		// Bắt buộc STARTTLS: máy chủ không hỗ trợ thì dừng, không gửi mật khẩu qua kết nối chưa mã hóa.
		smtp.setProperty("mail.smtp.starttls.enable", "true");
		smtp.setProperty("mail.smtp.starttls.required", "true");
		// Mặc định của thư viện là chờ mãi, một máy chủ SMTP treo sẽ giữ luồng gửi email.
		smtp.setProperty("mail.smtp.connectiontimeout", TIMEOUT_MILLIS);
		smtp.setProperty("mail.smtp.timeout", TIMEOUT_MILLIS);
		smtp.setProperty("mail.smtp.writetimeout", TIMEOUT_MILLIS);
		return sender;
	}

	/**
	 * Luồng riêng để SMTP chậm không chiếm luồng của request, STOMP hay bộ định thời. {@code defaultCandidate = false}
	 * để Spring không dùng luồng này cho việc khác. Phụ thuộc {@code entityManagerFactory} để khi tắt backend, các
	 * email còn trong hàng đợi được gửi trước khi kết nối CSDL đóng lại.
	 */
	@Bean(name = MAIL_TASK_EXECUTOR, defaultCandidate = false)
	@DependsOn("entityManagerFactory")
	ThreadPoolTaskExecutor mailTaskExecutor() {
		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setThreadNamePrefix("mail-");
		executor.setCorePoolSize(2);
		executor.setMaxPoolSize(2);
		executor.setQueueCapacity(500);
		executor.setWaitForTasksToCompleteOnShutdown(true);
		executor.setAwaitTerminationSeconds(15);
		return executor;
	}

}
