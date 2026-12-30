package com.teamwork.backend.auth.dto;

import com.teamwork.backend.common.json.StrictJsonDeserializers;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Dữ liệu đổi mật khẩu, theo mục 6.1 của {@code docs/api/auth.md}. Mật khẩu giữ nguyên từng ký tự, kể cả khoảng trắng.
 */
@PasswordsMatch
public record ChangePasswordRequest(

		@NotEmpty(message = "Mật khẩu hiện tại không được để trống")
		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		String currentPassword,

		@NotNull(message = "Mật khẩu mới không được để trống")
		@PasswordLength
		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		String newPassword,

		@NotNull(message = "Vui lòng nhập lại mật khẩu")
		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		String confirmPassword) implements PasswordConfirmation {

	@Override
	public String chosenPassword() {
		return this.newPassword;
	}

}
