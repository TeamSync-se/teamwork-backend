package com.teamwork.backend.user;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.user.dto.UpdateUserRequest;
import com.teamwork.backend.user.dto.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API về người dùng, theo mục 3 của {@code docs/api/auth.md}. Cần đăng nhập.
 */
@Tag(name = "Hồ sơ cá nhân")
@RestController
@RequestMapping("/api/users")
public class UserController {

	private final UserService userService;

	public UserController(UserService userService) {
		this.userService = userService;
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

}
