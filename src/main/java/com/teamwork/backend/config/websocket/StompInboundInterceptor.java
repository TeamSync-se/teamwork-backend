package com.teamwork.backend.config.websocket;

import java.security.Principal;
import java.util.List;
import java.util.regex.Matcher;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;

/**
 * Kiểm tra xác thực và phân quyền cho các khung STOMP từ client gửi lên ({@code clientInboundChannel}):
 * <ul>
 *   <li>{@code CONNECT}: giải mã JWT từ header {@code Authorization: Bearer <token>} bằng cùng {@link JwtDecoder}
 *       với REST, gắn {@link Principal} có tên là {@code userId} và lưu vào {@link StompSessionRegistry}.</li>
 *   <li>{@code SUBSCRIBE}: chỉ cho phép các đích trong {@link StompDestinations}; kênh nhóm phải là thành viên.</li>
 *   <li>{@code SEND}: từ chối toàn bộ vì việc gửi tin đi qua REST, tránh simple broker phát thẳng không qua kiểm
 *       tra dữ liệu và quyền.</li>
 * </ul>
 */
@Component
public class StompInboundInterceptor implements ChannelInterceptor {

	private static final String BEARER_PREFIX = "Bearer ";

	private static final String SEND_REJECTED_MESSAGE = "Không gửi tin qua WebSocket; dùng API gửi tin nhắn";

	private final JwtDecoder jwtDecoder;

	private final GroupAccessService groupAccessService;

	private final StompSessionRegistry sessionRegistry;

	public StompInboundInterceptor(JwtDecoder jwtDecoder, GroupAccessService groupAccessService,
			StompSessionRegistry sessionRegistry) {
		this.jwtDecoder = jwtDecoder;
		this.groupAccessService = groupAccessService;
		this.sessionRegistry = sessionRegistry;
	}

	@Override
	public Message<?> preSend(Message<?> message, MessageChannel channel) {
		StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
		if (accessor == null || accessor.getCommand() == null) {
			return message;
		}
		StompCommand command = accessor.getCommand();
		// STOMP 1.2 cho phép client mở phiên bằng khung STOMP thay cho CONNECT; cả hai phải qua cùng bước xác thực.
		if (command == StompCommand.CONNECT || command == StompCommand.STOMP) {
			handleConnect(accessor);
		}
		else if (command == StompCommand.SUBSCRIBE) {
			handleSubscribe(accessor);
		}
		else if (command == StompCommand.SEND) {
			throw new StompRejectedException(CommonErrorCode.BAD_REQUEST, SEND_REJECTED_MESSAGE);
		}
		return message;
	}

	private void handleConnect(StompHeaderAccessor accessor) {
		String authHeader = accessor.getFirstNativeHeader("Authorization");
		if (authHeader == null || !authHeader.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
			throw unauthorized();
		}
		String token = authHeader.substring(BEARER_PREFIX.length()).trim();
		if (token.isEmpty()) {
			throw unauthorized();
		}
		Jwt jwt;
		try {
			jwt = this.jwtDecoder.decode(token);
		}
		catch (JwtException ex) {
			throw new StompRejectedException(CommonErrorCode.UNAUTHORIZED,
					CommonErrorCode.UNAUTHORIZED.defaultMessage(), ex);
		}
		String subject = jwt.getSubject();
		Long userId = parsePositiveLong(subject);
		if (userId == null) {
			throw unauthorized();
		}
		accessor.setUser(new UsernamePasswordAuthenticationToken(subject, null, List.of()));
		this.sessionRegistry.register(accessor.getSessionId(), userId);
	}

	private void handleSubscribe(StompHeaderAccessor accessor) {
		Principal user = accessor.getUser();
		if (user == null) {
			throw unauthorized();
		}
		String destination = accessor.getDestination();
		if (destination == null) {
			throw notFound(null);
		}
		Matcher groupMatcher = matchGroupDestination(destination);
		if (groupMatcher != null) {
			Long groupId = parsePositiveLong(groupMatcher.group(1));
			Long userId = parsePositiveLong(user.getName());
			if (groupId == null || userId == null) {
				throw notFound(null);
			}
			try {
				this.groupAccessService.requireMember(groupId, userId);
			}
			catch (BusinessException ex) {
				throw notFound(ex);
			}
			return;
		}
		if (StompDestinations.USER_QUEUE.matcher(destination).matches()) {
			return;
		}
		throw notFound(null);
	}

	private static Matcher matchGroupDestination(String destination) {
		Matcher messagesMatcher = StompDestinations.GROUP_MESSAGES.matcher(destination);
		if (messagesMatcher.matches()) {
			return messagesMatcher;
		}
		Matcher threadMessagesMatcher = StompDestinations.GROUP_THREAD_MESSAGES.matcher(destination);
		return threadMessagesMatcher.matches() ? threadMessagesMatcher : null;
	}

	private static Long parsePositiveLong(String value) {
		if (value == null) {
			return null;
		}
		try {
			long parsed = Long.parseLong(value);
			return (parsed > 0) ? parsed : null;
		}
		catch (NumberFormatException ex) {
			return null;
		}
	}

	private static StompRejectedException unauthorized() {
		return new StompRejectedException(CommonErrorCode.UNAUTHORIZED, CommonErrorCode.UNAUTHORIZED.defaultMessage());
	}

	private static StompRejectedException notFound(Throwable cause) {
		return new StompRejectedException(CommonErrorCode.NOT_FOUND, GroupAccessService.GROUP_NOT_FOUND_MESSAGE, cause);
	}

}
