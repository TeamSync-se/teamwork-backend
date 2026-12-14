package com.teamwork.backend.config.websocket;

import java.nio.charset.StandardCharsets;

import com.teamwork.backend.common.error.CommonErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeType;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;

/**
 * Chuyển ngoại lệ phát sinh khi xử lý khung STOMP từ client thành khung {@code ERROR} theo hợp đồng issue #17:
 * header {@code message} mang mã lỗi như REST, body là thông điệp tiếng Việt UTF-8; lỗi không lường trước trả
 * {@code INTERNAL_ERROR} với thông điệp chung, không lộ chi tiết nội bộ. Spring tự đóng kết nối sau khung
 * {@code ERROR}.
 */
@Component
public class StompErrorHandler extends StompSubProtocolErrorHandler {

	private static final Logger log = LoggerFactory.getLogger(StompErrorHandler.class);

	private static final MimeType TEXT_PLAIN_UTF8 = new MimeType("text", "plain", StandardCharsets.UTF_8);

	@Override
	public Message<byte[]> handleClientMessageProcessingError(Message<byte[]> clientMessage, Throwable ex) {
		StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.ERROR);
		accessor.setLeaveMutable(true);
		accessor.setContentType(TEXT_PLAIN_UTF8);

		String receipt = extractReceipt(clientMessage);
		if (receipt != null) {
			accessor.setReceiptId(receipt);
		}

		StompRejectedException rejected = findRejectedException(ex);
		String messageText;
		if (rejected != null) {
			accessor.setMessage(rejected.getCode().code());
			messageText = (rejected.getMessage() != null) ? rejected.getMessage()
					: rejected.getCode().defaultMessage();
		}
		else {
			log.error("Lỗi không mong muốn khi xử lý khung STOMP từ client", ex);
			accessor.setMessage(CommonErrorCode.INTERNAL_ERROR.code());
			messageText = CommonErrorCode.INTERNAL_ERROR.defaultMessage();
		}
		return MessageBuilder.createMessage(messageText.getBytes(StandardCharsets.UTF_8),
				accessor.getMessageHeaders());
	}

	private static String extractReceipt(Message<byte[]> clientMessage) {
		if (clientMessage == null) {
			return null;
		}
		StompHeaderAccessor clientAccessor = MessageHeaderAccessor.getAccessor(clientMessage,
				StompHeaderAccessor.class);
		return (clientAccessor != null) ? clientAccessor.getReceipt() : null;
	}

	private static StompRejectedException findRejectedException(Throwable ex) {
		Throwable current = ex;
		while (current != null) {
			if (current instanceof StompRejectedException rejected) {
				return rejected;
			}
			current = current.getCause();
		}
		return null;
	}

}
