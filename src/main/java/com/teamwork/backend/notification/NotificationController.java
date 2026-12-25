package com.teamwork.backend.notification;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.notification.dto.NotificationResponse;
import com.teamwork.backend.notification.dto.ReadAllNotificationsResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Thông báo")
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

	private final NotificationService service;

	public NotificationController(NotificationService service) {
		this.service = service;
	}

	@GetMapping
	@Operation(summary = "Xem thông báo của tôi",
			description = "Dùng isRead để lọc trạng thái đã đọc; bỏ tham số để xem tất cả.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu isRead/page/size sai kiểu; VALIDATION_ERROR nếu page/size ngoài khoảng.")
	public PageResponse<NotificationResponse> list(@CurrentUserId Long userId,
			@RequestParam(defaultValue = "0") @Min(value = 0, message = "Số trang không được nhỏ hơn 0") int page,
			@RequestParam(defaultValue = "20") @Min(value = 1, message = "Số thông báo mỗi trang phải từ 1 đến 100")
			@Max(value = 100, message = "Số thông báo mỗi trang phải từ 1 đến 100") int size,
			@Parameter(description = "Chỉ nhận true/false viết thường. Bỏ tham số để lấy tất cả.",
					schema = @Schema(type = "boolean"))
			@RequestParam(required = false) String isRead) {
		return this.service.list(userId, parseIsRead(isRead), page, size);
	}

	@PatchMapping("/{notificationId}/read")
	@Operation(summary = "Đánh dấu một thông báo đã đọc")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — notificationId không phải số nguyên hợp lệ.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — thông báo không tồn tại hoặc không thuộc người gọi.")
	public NotificationResponse markRead(@CurrentUserId Long userId, @PathVariable Long notificationId) {
		return this.service.markRead(userId, notificationId);
	}

	@PatchMapping("/read-all")
	@Operation(summary = "Đánh dấu mọi thông báo của tôi đã đọc")
	public ReadAllNotificationsResponse markAllRead(@CurrentUserId Long userId) {
		return this.service.markAllRead(userId);
	}

	private static Boolean parseIsRead(String value) {
		if (value == null) {
			return null;
		}
		if ("true".equals(value)) {
			return true;
		}
		if ("false".equals(value)) {
			return false;
		}
		throw new BusinessException(CommonErrorCode.BAD_REQUEST, "Tham số isRead phải là true hoặc false");
	}
}
