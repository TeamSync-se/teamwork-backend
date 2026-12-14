package com.teamwork.backend.message;

import com.teamwork.backend.config.websocket.StompDestinations;
import com.teamwork.backend.message.dto.MessageResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Phát tin nhắn mới qua STOMP sau khi giao dịch lưu tin nhắn đã commit thành công (PA03 mục 3.2.4: lưu trước,
 * phát sau). Lỗi từ broker chỉ được ghi cảnh báo và không làm hỏng {@code POST} (NFR-06, UC06 kịch bản 5a).
 */
@Component
public class MessageBroadcastListener {

	private static final Logger log = LoggerFactory.getLogger(MessageBroadcastListener.class);

	private final SimpMessagingTemplate messagingTemplate;

	public MessageBroadcastListener(SimpMessagingTemplate messagingTemplate) {
		this.messagingTemplate = messagingTemplate;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onMessageSent(MessageSentEvent event) {
		MessageResponse message = event.message();
		Long groupId = message.groupId();
		try {
			this.messagingTemplate.convertAndSend(StompDestinations.groupMessages(groupId), message);
		}
		catch (RuntimeException ex) {
			log.warn("Không phát được tin nhắn {} của nhóm {} qua STOMP", message.id(), groupId, ex);
		}
	}

}
