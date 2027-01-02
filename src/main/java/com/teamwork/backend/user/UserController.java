package com.teamwork.backend.user;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.auth.PasswordService;
import com.teamwork.backend.auth.dto.ChangePasswordRequest;
import com.teamwork.backend.user.dto.UpdateUserRequest;
import com.teamwork.backend.user.dto.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * API về người dùng, theo mục 3 và mục 6.1 của {@code docs/api/auth.md}. Cần đăng nhập.
 */
@Tag(name = "Hồ sơ cá nhân")
@RestController
@RequestMapping("/api/users")
public class UserController {

	private final UserService userService;
	private final AvatarService avatarService;
	private final PasswordService passwordService;

	public UserController(UserService userService, AvatarService avatarService, PasswordService passwordService) {
		this.userService = userService;
		this.avatarService = avatarService;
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
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST nếu JSON sai hoặc trường sai kiểu; VALIDATION_ERROR nếu họ tên trống hoặc quá 100 ký tự.")
	@ApiResponse(responseCode = "401", description = "UNAUTHORIZED — thiếu JWT, JWT sai, hết hạn hoặc tài khoản không còn tồn tại.")
	public UserResponse updateMe(@CurrentUserId Long userId, @Valid @RequestBody UpdateUserRequest request) {
		return this.userService.updateCurrentUser(userId, request);
	}

	@PutMapping("/me/password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Đổi mật khẩu của tôi",
			description = "Token đăng nhập đã phát hành vẫn còn hiệu lực tới khi hết hạn.")
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu JSON sai hoặc trường sai kiểu; VALIDATION_ERROR nếu sai mật khẩu hiện tại, mật khẩu mới sai quy tắc, "
					+ "không khớp xác nhận hoặc trùng mật khẩu hiện tại.")
	@ApiResponse(responseCode = "401", description = "UNAUTHORIZED — thiếu JWT, JWT sai, hết hạn hoặc tài khoản không còn tồn tại.")
	public void changePassword(@CurrentUserId Long userId, @Valid @RequestBody ChangePasswordRequest request) {
		this.passwordService.changePassword(userId, request);
	}

	@PostMapping(path = "/me/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
			content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
					schema = @Schema(implementation = AvatarForm.class)))
	@Operation(summary = "Đặt hoặc đổi ảnh đại diện của tôi",
			description = "Gửi đúng một tệp JPG hoặc PNG tối đa 5 MiB. Ảnh cũ được thay ngay.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "VALIDATION_ERROR — thiếu file, gửi nhiều hơn một tệp, tệp rỗng hoặc không phải JPG/PNG.")
	@ApiResponse(responseCode = "401",
			description = "UNAUTHORIZED — thiếu JWT, JWT sai, hết hạn hoặc tài khoản không còn tồn tại.")
	@ApiResponse(responseCode = "413", description = "PAYLOAD_TOO_LARGE — tệp vượt quá 5 MiB.")
	@ApiResponse(responseCode = "415", description = "UNSUPPORTED_MEDIA_TYPE — request không phải multipart/form-data.")
	@ApiResponse(responseCode = "500", description = "INTERNAL_ERROR — lỗi không lường trước ở backend.")
	@ApiResponse(responseCode = "502", description = "EXTERNAL_SERVICE_ERROR — dịch vụ lưu trữ ảnh (R2) trả lỗi.")
	@ApiResponse(responseCode = "503", description = "EXTERNAL_SERVICE_ERROR — dịch vụ lưu trữ ảnh (R2) không phản hồi.")
	public UserResponse changeAvatar(@CurrentUserId Long userId,
			@Parameter(hidden = true) @RequestParam MultiValueMap<String, MultipartFile> files) {
		return this.avatarService.change(userId, files);
	}

	@DeleteMapping("/me/avatar")
	@Operation(summary = "Gỡ ảnh đại diện của tôi", description = "Chưa có ảnh thì vẫn trả 200.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "401",
			description = "UNAUTHORIZED — thiếu JWT, JWT sai, hết hạn hoặc tài khoản không còn tồn tại.")
	@ApiResponse(responseCode = "500", description = "INTERNAL_ERROR — lỗi không lường trước ở backend.")
	public UserResponse removeAvatar(@CurrentUserId Long userId) {
		return this.avatarService.remove(userId);
	}

	/** Chỉ mô tả phần multipart mà client gửi; controller vẫn dùng chung bộ kiểm tra tải tệp. */
	@Schema(name = "AvatarUploadForm")
	record AvatarForm(
			@Schema(type = "string", format = "binary", requiredMode = Schema.RequiredMode.REQUIRED,
					description = "Đúng một tệp JPG hoặc PNG tối đa 5 MiB.")
			String file) {
	}

}
