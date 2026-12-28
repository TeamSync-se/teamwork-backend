package com.teamwork.backend.user;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.auth.PasswordService;
import com.teamwork.backend.auth.dto.ChangePasswordRequest;
import com.teamwork.backend.user.dto.UpdateUserRequest;
import com.teamwork.backend.user.dto.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API về người dùng, theo mục 3 và mục 6.1 của {@code docs/api/auth.md}. Cần đăng nhập.
 */
@Tag(name = "Hồ sơ cá nhân")
@RestController
@RequestMapping("/api/users")
public class UserController {

	private final UserService userService;

	private final PasswordService passwordService;

	public UserController(UserService userService, PasswordService passwordService) {
		this.userService = userService;
		this.passwordService = passwordService;
	}

	@GetMapping("/me")
	@Operation(summary = "Xem hồ sơ của tôi")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "401", description = "UNAUTHORIZED — thiếu JWT, JWT sai, hết hạn hoặc tài khoản không còn tồn tại.")
	public UserResponse me(@CurrentUserId Long userId) {
		return this.userService.getCurrentUser(userId);
	}

	@PatchMapping("/me")
	@Operation(summary = "Sửa họ tên của tôi",
			description = "Bỏ khoảng trắng hai đầu họ tên.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST nếu JSON sai; VALIDATION_ERROR nếu họ tên trống hoặc quá 100 ký tự.")
	@ApiResponse(responseCode = "401", description = "UNAUTHORIZED — thiếu JWT, JWT sai, hết hạn hoặc tài khoản không còn tồn tại.")
	public UserResponse updateMe(@CurrentUserId Long userId, @Valid @RequestBody UpdateUserRequest request) {
		return this.userService.updateCurrentUser(userId, request);
	}

	@PutMapping("/me/password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Đổi mật khẩu của tôi",
			description = "Token đăng nhập đã phát hành vẫn còn hiệu lực tới khi hết hạn.")
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu JSON sai; VALIDATION_ERROR nếu sai mật khẩu hiện tại, mật khẩu mới sai quy tắc, "
					+ "không khớp xác nhận hoặc trùng mật khẩu hiện tại.")
	@ApiResponse(responseCode = "401", description = "UNAUTHORIZED — thiếu JWT, JWT sai, hết hạn hoặc tài khoản không còn tồn tại.")
	public void changePassword(@CurrentUserId Long userId, @Valid @RequestBody ChangePasswordRequest request) {
		this.passwordService.changePassword(userId, request);
	}

}
