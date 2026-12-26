package com.teamwork.backend.auth;

import java.util.Optional;

import com.teamwork.backend.common.mail.EmailMessage;
import com.teamwork.backend.config.MailProperties;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Soạn email chứa liên kết đặt lại mật khẩu (#36). */
@Component
public class PasswordResetEmailComposer {

	private final UserRepository userRepository;

	private final PasswordResetTokenService tokenService;

	private final MailProperties mail;

	public PasswordResetEmailComposer(UserRepository userRepository, PasswordResetTokenService tokenService,
			MailProperties mail) {
		this.userRepository = userRepository;
		this.tokenService = tokenService;
		this.mail = mail;
	}

	/** @return rỗng khi tài khoản không còn tồn tại */
	@Transactional(readOnly = true)
	public Optional<EmailMessage> compose(Long userId) {
		return this.userRepository.findById(userId).map(this::toEmail);
	}

	private EmailMessage toEmail(User user) {
		String body = """
				Xin chào %s,

				Chúng tôi nhận được yêu cầu đặt lại mật khẩu cho tài khoản TeamSync của bạn.

				Đặt mật khẩu mới: %s/reset-password?token=%s

				Liên kết hết hạn sau %d phút và chỉ dùng được một lần. Nếu bạn không yêu cầu, hãy bỏ qua email này; mật khẩu của bạn không thay đổi.
				""".formatted(user.getFullName(), this.mail.frontendUrl(), this.tokenService.issue(user),
				PasswordResetTokenService.TTL.toMinutes());
		return new EmailMessage(user.getEmail(), "[TeamSync] Đặt lại mật khẩu", body);
	}

}
