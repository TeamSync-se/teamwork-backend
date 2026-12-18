package com.teamwork.backend.thread;

import com.teamwork.backend.thread.dto.ThreadMessageResponse;

/**
 * Sự kiện nội bộ phát ra khi một phản hồi thread mới đã được lưu trong giao dịch hiện tại;
 * {@link ThreadMessageBroadcastListener} chỉ đẩy qua STOMP sau khi giao dịch commit thành công.
 */
public record ThreadMessageSentEvent(ThreadMessageResponse message) {

}
