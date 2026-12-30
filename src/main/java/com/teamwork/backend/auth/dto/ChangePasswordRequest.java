package com.teamwork.backend.auth.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * Dữ liệu đổi mật khẩu, theo mục 6.1 của {@code docs/api/auth.md}. Mật khẩu giữ nguyên từng ký tự, kể cả khoảng trắng.
 */
@PasswordsMatch
public record ChangePasswordRequest(

		@NotEmpty(message = "Mật khẩu hiện tại không được để trống")
		String currentPassword,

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
