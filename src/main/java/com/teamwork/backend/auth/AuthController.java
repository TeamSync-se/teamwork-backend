package com.teamwork.backend.auth;

import com.teamwork.backend.auth.dto.ForgotPasswordRequest;
import com.teamwork.backend.auth.dto.LoginRequest;
import com.teamwork.backend.auth.dto.LoginResponse;
import com.teamwork.backend.auth.dto.RegisterRequest;
import com.teamwork.backend.auth.dto.ResetPasswordRequest;
import com.teamwork.backend.user.dto.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API đăng ký, đăng nhập và đặt lại mật khẩu, theo {@code docs/api/auth.md}. Không cần đăng nhập (xem {@code SecurityConfig}).
 */
@Tag(name = "Tài khoản")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

	private final AuthService authService;

	private final PasswordService passwordService;

	public AuthController(AuthService authService, PasswordService passwordService) {
		this.authService = authService;
		this.passwordService = passwordService;
	}

	@PostMapping("/register")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Đăng ký tài khoản",
			description = "Họ tên và email được bỏ khoảng trắng ở hai đầu. Mật khẩu giữ nguyên nội dung; xác nhận phải khớp.")
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu JSON sai hoặc trường sai kiểu; VALIDATION_ERROR nếu dữ liệu đăng ký sai quy tắc hoặc hai mật khẩu không khớp.")
	@ApiResponse(responseCode = "409", description = "EMAIL_ALREADY_EXISTS — email đã được dùng.")
	@SecurityRequirements
	public UserResponse register(@Valid @RequestBody RegisterRequest request) {
		return this.authService.register(request);
	}

	@PostMapping("/login")
	@Operation(summary = "Đăng nhập và nhận token",
			description = "Dùng accessToken trong Authorize để gọi API cần đăng nhập.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu JSON sai hoặc trường sai kiểu; VALIDATION_ERROR nếu email sai định dạng hoặc thiếu thông tin đăng nhập.")
	@ApiResponse(responseCode = "401", description = "INVALID_CREDENTIALS — sai email hoặc mật khẩu.")
	@SecurityRequirements
	public LoginResponse login(@Valid @RequestBody LoginRequest request) {
		return this.authService.login(request);
	}

	@PostMapping("/forgot-password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Yêu cầu gửi email đặt lại mật khẩu",
			description = "Luôn trả 204 khi email đúng định dạng, kể cả khi email không có tài khoản. "
					+ "Mỗi tài khoản nhận tối đa 1 email mỗi 60 giây.")
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu JSON sai hoặc trường sai kiểu; VALIDATION_ERROR nếu email trống hoặc sai định dạng.")
	@SecurityRequirements
	public void forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
		this.passwordService.requestReset(request);
	}

	@PostMapping("/reset-password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Đặt lại mật khẩu bằng token trong email",
			description = "Token hết hạn sau 30 phút và chỉ dùng được một lần. Không trả token đăng nhập.")
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu JSON sai hoặc trường sai kiểu; VALIDATION_ERROR nếu mật khẩu mới sai quy tắc, không khớp xác nhận "
					+ "hoặc trùng mật khẩu hiện tại; INVALID_RESET_TOKEN nếu token không dùng được.")
	@SecurityRequirements
	public void resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
		this.passwordService.resetPassword(request);
	}

}
