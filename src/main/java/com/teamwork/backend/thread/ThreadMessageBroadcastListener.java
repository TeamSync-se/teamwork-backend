package com.teamwork.backend.thread;

import com.teamwork.backend.config.websocket.StompDestinations;
import com.teamwork.backend.thread.dto.ThreadMessageResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Phát phản hồi thread mới qua STOMP sau khi giao dịch lưu phản hồi đã commit thành công (PA03 mục 3.2.4:
 * lưu trước, phát sau). Lỗi từ broker chỉ được ghi cảnh báo và không làm hỏng {@code POST}.
 */
@Component
public class ThreadMessageBroadcastListener {

	private static final Logger log = LoggerFactory.getLogger(ThreadMessageBroadcastListener.class);

	private final SimpMessagingTemplate messagingTemplate;

	public ThreadMessageBroadcastListener(SimpMessagingTemplate messagingTemplate) {
		this.messagingTemplate = messagingTemplate;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onThreadMessageSent(ThreadMessageSentEvent event) {
		ThreadMessageResponse message = event.message();
		Long groupId = message.groupId();
		try {
			this.messagingTemplate.convertAndSend(StompDestinations.groupThreadMessages(groupId), message);
		}
		catch (RuntimeException ex) {
			log.warn("Không phát được phản hồi thread {} của nhóm {} qua STOMP", message.id(), groupId, ex);
		}
	}

}
