package com.teamwork.backend.auth.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Dữ liệu đặt lại mật khẩu, theo mục 6.3 của {@code docs/api/auth.md}.
 *
 * @param token token trong liên kết đặt lại; không có ràng buộc ở đây vì thiếu token trả {@code INVALID_RESET_TOKEN} như
 * mọi token hỏng khác, không trả {@code VALIDATION_ERROR}
 */
@PasswordsMatch
public record ResetPasswordRequest(

		String token,

		@NotNull(message = "Mật khẩu mới không được để trống")
		@PasswordLength
		String newPassword,

		@NotNull(message = "Vui lòng nhập lại mật khẩu")
		String confirmPassword) implements PasswordConfirmation {

	@Override
	public String chosenPassword() {
		return this.newPassword;
	}

}
