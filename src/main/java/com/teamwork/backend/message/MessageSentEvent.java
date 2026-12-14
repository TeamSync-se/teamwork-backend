package com.teamwork.backend.message;

import com.teamwork.backend.message.dto.MessageResponse;

/**
 * Sự kiện nội bộ phát ra khi một tin nhắn mới đã được lưu trong giao dịch hiện tại; {@link MessageBroadcastListener}
 * chỉ đẩy qua STOMP sau khi giao dịch commit thành công.
 */
public record MessageSentEvent(MessageResponse message) {

}
