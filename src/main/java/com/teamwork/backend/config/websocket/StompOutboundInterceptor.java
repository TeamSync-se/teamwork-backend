package com.teamwork.backend.config.websocket;

import java.util.regex.Matcher;

import com.teamwork.backend.common.access.GroupAccessService;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

/**
 * Kiểm tra lại tư cách thành viên nhóm trước khi đẩy khung {@code MESSAGE} tới client ({@code clientOutboundChannel}).
 * <p>
 * Heartbeat giữ kết nối sống không giới hạn và token chỉ kiểm tra lúc {@code CONNECT}, nên chỉ kiểm tra ở
 * {@code SUBSCRIBE} là chưa đủ: thành viên bị loại khỏi nhóm phải ngừng nhận tin ngay khi có tin mới.
 */
@Component
public class StompOutboundInterceptor implements ChannelInterceptor {

	private final StompSessionRegistry sessionRegistry;

	private final GroupAccessService groupAccessService;

	public StompOutboundInterceptor(StompSessionRegistry sessionRegistry, GroupAccessService groupAccessService) {
		this.sessionRegistry = sessionRegistry;
		this.groupAccessService = groupAccessService;
	}

	@Override
	public Message<?> preSend(Message<?> message, MessageChannel channel) {
		// SimpleBrokerMessageHandler tạo SimpMessageHeaderAccessor (lớp cha của StompHeaderAccessor), nên đọc qua
		// SimpMessageHeaderAccessor để không bị null.
		SimpMessageHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message,
				SimpMessageHeaderAccessor.class);
		if (accessor == null || accessor.getMessageType() != SimpMessageType.MESSAGE) {
			return message;
		}
		String destination = accessor.getDestination();
		if (destination == null) {
			return message;
		}
		Matcher matcher = StompDestinations.GROUP_TOPIC_PREFIX.matcher(destination);
		if (!matcher.find()) {
			return message;
		}
		Long groupId = parseLong(matcher.group(1));
		Long userId = this.sessionRegistry.userIdOf(accessor.getSessionId());
		if (groupId == null || userId == null || !this.groupAccessService.isMember(groupId, userId)) {
			// Bỏ khung im lặng thay vì ném lỗi để phiên của các kênh khác không bị ảnh hưởng không cần thiết.
			return null;
		}
		return message;
	}

	private static Long parseLong(String value) {
		try {
			return Long.valueOf(value);
		}
		catch (NumberFormatException ex) {
			return null;
		}
	}

}
