package com.teamwork.backend.auth.dto;

import com.teamwork.backend.common.json.StrictJsonDeserializers;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Dữ liệu đăng ký tài khoản, theo mục 1 của {@code docs/api/auth.md}.
 * <p>
 * Họ tên và email được bỏ khoảng trắng ở hai đầu trước khi kiểm tra. Mật khẩu giữ nguyên từng ký tự, kể cả
 * khoảng trắng.
 */
@PasswordsMatch
public record RegisterRequest(

		@Schema(description = "Bỏ khoảng trắng hai đầu trước khi kiểm tra.")
		@NotBlank(message = "Họ tên không được để trống")
		@Size(max = 100, message = "Họ tên tối đa 100 ký tự")
		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		String fullName,

		@Schema(description = "Bỏ khoảng trắng hai đầu và không phân biệt hoa thường.", example = "nguoi-dung@example.com")
		@NotBlank(message = "Email không được để trống")
		@Email(message = "Email không đúng định dạng")
		@Size(max = 255, message = "Email tối đa 255 ký tự")
		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		String email,

		@Schema(accessMode = Schema.AccessMode.WRITE_ONLY,
				description = "Từ 8 đến 64 đơn vị UTF-16 theo độ dài chuỗi Java, tối đa 72 byte UTF-8. "
						+ "Ký tự ngoài BMP, ví dụ một số emoji, tính là hai đơn vị. Giữ nguyên khoảng trắng.")
		@NotNull(message = "Mật khẩu không được để trống")
		@PasswordLength
		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		String password,

		@Schema(accessMode = Schema.AccessMode.WRITE_ONLY, description = "Phải khớp hoàn toàn với password.")
		@NotNull(message = "Vui lòng nhập lại mật khẩu")
		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		String confirmPassword) implements PasswordConfirmation {

	public RegisterRequest {
		fullName = (fullName != null) ? fullName.strip() : null;
		email = (email != null) ? email.strip() : null;
	}

	@Override
	public String chosenPassword() {
		return this.password;
	}

}
