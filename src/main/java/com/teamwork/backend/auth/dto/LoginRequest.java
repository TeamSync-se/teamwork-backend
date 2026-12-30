package com.teamwork.backend.auth.dto;

import com.teamwork.backend.common.json.StrictJsonDeserializers;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Dữ liệu đăng nhập, theo mục 2 của {@code docs/api/auth.md}.
 * <p>
 * Email được bỏ khoảng trắng ở hai đầu. Mật khẩu giữ nguyên từng ký tự và chỉ cần không rỗng: đăng ký cho phép
 * mật khẩu gồm toàn khoảng trắng, nên không dùng {@code @NotBlank}.
 */
public record LoginRequest(

		@NotBlank(message = "Email không được để trống")
		@Email(message = "Email không đúng định dạng")
		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		String email,

		@Schema(accessMode = Schema.AccessMode.WRITE_ONLY, minLength = 1,
				description = "Giữ nguyên từng ký tự. Chỉ kiểm tra không rỗng trước khi xác thực.")
		@NotEmpty(message = "Mật khẩu không được để trống")
		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		String password) {

	public LoginRequest {
		email = (email != null) ? email.strip() : null;
	}

}
