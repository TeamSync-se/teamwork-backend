package com.teamwork.backend.notification.webpush;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.common.error.FieldValidationException;
import com.teamwork.backend.notification.webpush.dto.WebPushConfigResponse;
import com.teamwork.backend.notification.webpush.dto.WebPushSubscriptionRequest;
import com.teamwork.backend.notification.webpush.dto.WebPushSubscriptionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Web Push")
@RestController
@RequestMapping("/api/web-push")
class WebPushController {

	private final WebPushSubscriptionService subscriptions;

	WebPushController(WebPushSubscriptionService subscriptions) {
		this.subscriptions = subscriptions;
	}

	@GetMapping("/config")
	@Operation(summary = "Lấy cấu hình Web Push",
			description = "Khi Web Push tắt, publicKey bằng null và API hủy đăng ký vẫn hoạt động.")
	public WebPushConfigResponse config() {
		return this.subscriptions.config();
	}

	@PostMapping("/subscriptions")
	@Operation(summary = "Đăng ký hoặc cập nhật Web Push",
			description = "Tài khoản lấy từ JWT. Đăng ký lại cùng endpoint và tài khoản giữ nguyên ID.")
	@ApiResponse(responseCode = "200", description = "Đã cập nhật đăng ký", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "201", description = "Đã tạo đăng ký", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST nếu JSON sai kiểu, VALIDATION_ERROR nếu dữ liệu không hợp lệ.")
	@ApiResponse(responseCode = "409", description = "PUSH_SUBSCRIPTION_CONFLICT — Endpoint đã được đăng ký.")
	@ApiResponse(responseCode = "503", description = "WEB_PUSH_DISABLED — Web Push đang tắt.")
	public ResponseEntity<WebPushSubscriptionResponse> register(@CurrentUserId Long userId,
			@RequestBody WebPushSubscriptionRequest request) throws FieldValidationException {
		var result = this.subscriptions.register(userId, request);
		HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
		return ResponseEntity.status(status).body(new WebPushSubscriptionResponse(result.id()));
	}

	@DeleteMapping("/subscriptions/{subscriptionId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Hủy đăng ký Web Push theo ID")
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — ID không phải số nguyên.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — Không tìm thấy đăng ký của tài khoản hiện tại.")
	public void remove(@CurrentUserId Long userId, @PathVariable("subscriptionId") long subscriptionId) {
		this.subscriptions.remove(userId, subscriptionId);
	}

}
