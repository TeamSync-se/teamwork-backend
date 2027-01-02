package com.teamwork.backend.user.dto;

import com.teamwork.backend.common.json.StrictJsonDeserializers;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Dữ liệu cập nhật thông tin cá nhân của người đang đăng nhập ({@code PATCH /api/users/me}), theo mục 3 của
 * {@code docs/api/auth.md}.
 * <p>
 * Chỉ có họ tên được sửa, theo cùng quy tắc như khi đăng ký ({@code RegisterRequest}). Các trường khác frontend gửi
 * kèm (như {@code email}, {@code password}, {@code id}) bị bỏ qua: email cố định, mật khẩu đổi ở API riêng, và tài
 * khoản được sửa luôn là tài khoản trong token.
 */
public record UpdateUserRequest(

		@NotBlank(message = "Họ tên không được để trống")
		@Size(max = 100, message = "Họ tên tối đa 100 ký tự")
		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		String fullName) {

	public UpdateUserRequest {
		fullName = (fullName != null) ? fullName.strip() : null;
	}

}
