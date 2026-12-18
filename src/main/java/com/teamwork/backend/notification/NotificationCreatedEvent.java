package com.teamwork.backend.notification;

/** Chỉ được phát ra trong giao dịch đã lưu thành công thông báo. */
public record NotificationCreatedEvent(Notification notification) {
}
