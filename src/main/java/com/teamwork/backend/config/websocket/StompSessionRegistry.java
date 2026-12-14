package com.teamwork.backend.config.websocket;

import java.util.concurrent.ConcurrentHashMap;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

/**
 * Lưu ánh xạ {@code sessionId -> userId} của các phiên WebSocket/STOMP đã xác thực thành công ở khung {@code CONNECT}.
 * <p>
 * Dùng ở {@link StompOutboundInterceptor} để tra {@code userId} và kiểm tra lại tư cách thành viên khi đẩy tin, bảo
 * đảm người vừa bị loại khỏi nhóm ngừng nhận tin ngay cả khi phiên vẫn đang mở.
 */
@Component
public class StompSessionRegistry {

	private final ConcurrentHashMap<String, Long> sessions = new ConcurrentHashMap<>();

	public void register(String sessionId, Long userId) {
		if (sessionId != null && userId != null) {
			this.sessions.put(sessionId, userId);
		}
	}

	public Long userIdOf(String sessionId) {
		return (sessionId != null) ? this.sessions.get(sessionId) : null;
	}

	public void remove(String sessionId) {
		if (sessionId != null) {
			this.sessions.remove(sessionId);
		}
	}

	@EventListener
	public void onSessionDisconnect(SessionDisconnectEvent event) {
		remove(event.getSessionId());
	}

}
