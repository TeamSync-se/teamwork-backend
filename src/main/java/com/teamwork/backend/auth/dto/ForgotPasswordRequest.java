package com.teamwork.backend.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** Dữ liệu yêu cầu đặt lại mật khẩu, theo mục 6.2 của {@code docs/api/auth.md}. Email được bỏ khoảng trắng ở hai đầu. */
public record ForgotPasswordRequest(

		@NotBlank(message = "Email không được để trống")
		@Email(message = "Email không đúng định dạng")
		String email) {

	public ForgotPasswordRequest {
		email = (email != null) ? email.strip() : null;
	}

}
