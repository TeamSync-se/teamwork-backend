package com.teamwork.backend.auth;

import java.util.List;

import com.teamwork.backend.auth.PasswordResetTokenService.ResetToken;
import com.teamwork.backend.auth.dto.ChangePasswordRequest;
import com.teamwork.backend.auth.dto.ForgotPasswordRequest;
import com.teamwork.backend.auth.dto.ResetPasswordRequest;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.error.FieldErrorDetail;
import com.teamwork.backend.common.error.FieldValidationException;
import com.teamwork.backend.common.mail.EmailService;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Đổi mật khẩu, quên mật khẩu và đặt lại mật khẩu (FR-03, #36), theo mục 6 của {@code docs/api/auth.md}. Token đăng nhập
 * đã phát hành vẫn còn hiệu lực sau khi mật khẩu đổi.
 */
@Service
public class PasswordService {

	private static final String RESET_EMAIL_EVENT = "PASSWORD_RESET";

	private final UserRepository userRepository;

	private final PasswordEncoder passwordEncoder;

	private final PasswordResetTokenService resetTokens;

	private final PasswordResetThrottle resetThrottle;

	private final PasswordResetEmailComposer resetEmailComposer;

	private final EmailService emailService;

	PasswordService(UserRepository userRepository, PasswordEncoder passwordEncoder,
			PasswordResetTokenService resetTokens, PasswordResetThrottle resetThrottle,
			PasswordResetEmailComposer resetEmailComposer, EmailService emailService) {
		this.userRepository = userRepository;
		this.passwordEncoder = passwordEncoder;
		this.resetTokens = resetTokens;
		this.resetThrottle = resetThrottle;
		this.resetEmailComposer = resetEmailComposer;
		this.emailService = emailService;
	}

	/**
	 * Đổi mật khẩu của người đang đăng nhập.
	 *
	 * @param userId id lấy từ token, không lấy từ dữ liệu frontend gửi lên
	 * @throws FieldValidationException khi sai mật khẩu hiện tại hoặc mật khẩu mới trùng mật khẩu hiện tại. Không trả 401,
	 * vì frontend coi 401 là phiên đã hết và đăng xuất người dùng
	 * @throws BusinessException với mã {@code UNAUTHORIZED} khi tài khoản không còn tồn tại
	 */
	@Transactional
	public void changePassword(Long userId, ChangePasswordRequest request) {
		User user = this.userRepository.findByIdForUpdate(userId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
		if (!isCurrentPassword(request.currentPassword(), user)) {
			throw fieldError("currentPassword", "Mật khẩu hiện tại không đúng");
		}
		setNewPassword(user, request.newPassword());
	}

	/**
	 * Gửi email chứa liên kết đặt lại, nếu email có tài khoản và chưa quá giới hạn gửi. Không báo cho nơi gọi biết có gửi
	 * hay không. Token được tạo và email được gửi ở luồng riêng, nên thời gian trả lời gần như không phụ thuộc việc email
	 * có tài khoản.
	 */
	public void requestReset(ForgotPasswordRequest request) {
		this.userRepository.findByEmail(User.normalizeEmail(request.email()))
			.map(User::getId)
			.filter(this.resetThrottle::tryAcquire)
			.ifPresent((userId) -> this.emailService.sendLater(RESET_EMAIL_EVENT, userId, userId,
					() -> this.resetEmailComposer.compose(userId)));
	}

	/**
	 * Đặt mật khẩu mới bằng token trong email. Khóa dòng người dùng trước khi so dấu vân tay, nên hai request cùng token
	 * đến cùng lúc thì chỉ một request thành công.
	 *
	 * @throws BusinessException với mã {@link AuthErrorCode#INVALID_RESET_TOKEN} khi token không dùng được
	 * @throws FieldValidationException khi mật khẩu mới trùng mật khẩu hiện tại; token vẫn dùng tiếp được
	 */
	@Transactional
	public void resetPassword(ResetPasswordRequest request) {
		ResetToken token = this.resetTokens.verify(request.token()).orElseThrow(PasswordService::invalidResetToken);
		User user = this.userRepository.findByIdForUpdate(token.userId())
			.filter((found) -> this.resetTokens.isUnused(token, found))
			.orElseThrow(PasswordService::invalidResetToken);
		setNewPassword(user, request.newPassword());
	}

	private void setNewPassword(User user, String newPassword) {
		if (isCurrentPassword(newPassword, user)) {
			throw fieldError("newPassword", "Mật khẩu mới phải khác mật khẩu hiện tại");
		}
		user.changePasswordHash(this.passwordEncoder.encode(newPassword));
	}

	private boolean isCurrentPassword(String password, User user) {
		return !AuthService.exceedsBcryptLimit(password)
				&& this.passwordEncoder.matches(password, user.getPasswordHash());
	}

	private static BusinessException invalidResetToken() {
		return new BusinessException(AuthErrorCode.INVALID_RESET_TOKEN);
	}

	private static FieldValidationException fieldError(String field, String message) {
		return new FieldValidationException(List.of(new FieldErrorDetail(field, message)));
	}

}
