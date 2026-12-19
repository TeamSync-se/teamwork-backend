package com.teamwork.backend.notification;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.notification.dto.NotificationResponse;
import com.teamwork.backend.notification.dto.ReadAllNotificationsResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

	private final NotificationService service;

	public NotificationController(NotificationService service) {
		this.service = service;
	}

	@GetMapping
	public PageResponse<NotificationResponse> list(@CurrentUserId Long userId,
			@RequestParam(defaultValue = "0") @Min(value = 0, message = "Số trang không được nhỏ hơn 0") int page,
			@RequestParam(defaultValue = "20") @Min(value = 1, message = "Số thông báo mỗi trang phải từ 1 đến 100")
			@Max(value = 100, message = "Số thông báo mỗi trang phải từ 1 đến 100") int size,
			@RequestParam(required = false) String isRead) {
		return this.service.list(userId, parseIsRead(isRead), page, size);
	}

	@PatchMapping("/{notificationId}/read")
	public NotificationResponse markRead(@CurrentUserId Long userId, @PathVariable Long notificationId) {
		return this.service.markRead(userId, notificationId);
	}

	@PatchMapping("/read-all")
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
