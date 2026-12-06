package com.teamwork.backend.group.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Dữ liệu gửi lời mời, theo mục 5 của {@code docs/api/groups.md}.
 * <p>
 * Email được bỏ khoảng trắng ở hai đầu trước khi kiểm tra. Việc chuyển về chữ thường do service làm, như khi đăng
 * nhập.
 */
public record CreateInvitationRequest(

		@NotBlank(message = "Email không được để trống")
		@Email(message = "Email không đúng định dạng")
		@Size(max = 255, message = "Email tối đa 255 ký tự")
		String email) {

	public CreateInvitationRequest {
		email = (email != null) ? email.strip() : null;
	}

}
