package com.teamwork.backend.user;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.auth.PasswordService;
import com.teamwork.backend.auth.dto.ChangePasswordRequest;
import com.teamwork.backend.user.dto.UpdateUserRequest;
import com.teamwork.backend.user.dto.UserResponse;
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
	public UserResponse me(@CurrentUserId Long userId) {
		return this.userService.getCurrentUser(userId);
	}

	@PatchMapping("/me")
	public UserResponse updateMe(@CurrentUserId Long userId, @Valid @RequestBody UpdateUserRequest request) {
		return this.userService.updateCurrentUser(userId, request);
	}

	@PutMapping("/me/password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void changePassword(@CurrentUserId Long userId, @Valid @RequestBody ChangePasswordRequest request) {
		this.passwordService.changePassword(userId, request);
	}

}
