package com.teamwork.backend.auth;

import com.teamwork.backend.auth.dto.ForgotPasswordRequest;
import com.teamwork.backend.auth.dto.LoginRequest;
import com.teamwork.backend.auth.dto.LoginResponse;
import com.teamwork.backend.auth.dto.RegisterRequest;
import com.teamwork.backend.auth.dto.ResetPasswordRequest;
import com.teamwork.backend.user.dto.UserResponse;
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
	public UserResponse register(@Valid @RequestBody RegisterRequest request) {
		return this.authService.register(request);
	}

	@PostMapping("/login")
	public LoginResponse login(@Valid @RequestBody LoginRequest request) {
		return this.authService.login(request);
	}

	@PostMapping("/forgot-password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
		this.passwordService.requestReset(request);
	}

	@PostMapping("/reset-password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
		this.passwordService.resetPassword(request);
	}

}
