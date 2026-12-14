package com.teamwork.backend.config;

import java.util.List;

import com.teamwork.backend.config.websocket.StompErrorHandler;
import com.teamwork.backend.config.websocket.StompInboundInterceptor;
import com.teamwork.backend.config.websocket.StompOutboundInterceptor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.converter.ByteArrayMessageConverter;
import org.springframework.messaging.converter.DefaultContentTypeResolver;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.converter.MessageConverter;
import org.springframework.messaging.converter.StringMessageConverter;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cấu hình hạ tầng WebSocket/STOMP (issue #17): endpoint thuần {@code /ws} (không SockJS), simple broker trong bộ
 * nhớ cho {@code /topic} và {@code /queue}, heartbeat 10 giây, kiểm tra origin từ {@link CorsProperties} và gắn hai
 * interceptor xác thực/phân quyền trên kênh vào và kênh ra.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

	private static final long[] HEARTBEAT_MS = new long[] { 10000L, 10000L };

	private final CorsProperties corsProperties;

	private final StompErrorHandler stompErrorHandler;

	private final StompInboundInterceptor inboundInterceptor;

	private final StompOutboundInterceptor outboundInterceptor;

	private final TaskScheduler messageBrokerTaskScheduler;

	private final JsonMapper jsonMapper;

	/**
	 * {@code messageBrokerTaskScheduler} do chính {@code @EnableWebSocketMessageBroker} tạo và quản lý vòng đời; cần
	 * {@code @Lazy} vì bean đó lại phụ thuộc cấu hình này (cách Spring hướng dẫn cho heartbeat của simple broker).
	 */
	public WebSocketConfig(CorsProperties corsProperties, StompErrorHandler stompErrorHandler,
			StompInboundInterceptor inboundInterceptor, StompOutboundInterceptor outboundInterceptor,
			@Lazy @Qualifier("messageBrokerTaskScheduler") TaskScheduler messageBrokerTaskScheduler,
			JsonMapper jsonMapper) {
		this.corsProperties = corsProperties;
		this.stompErrorHandler = stompErrorHandler;
		this.inboundInterceptor = inboundInterceptor;
		this.outboundInterceptor = outboundInterceptor;
		this.messageBrokerTaskScheduler = messageBrokerTaskScheduler;
		this.jsonMapper = jsonMapper;
	}

	@Override
	public void registerStompEndpoints(StompEndpointRegistry registry) {
		registry.addEndpoint("/ws")
			.setAllowedOrigins(this.corsProperties.allowedOrigins().toArray(String[]::new));
		registry.setErrorHandler(this.stompErrorHandler);
	}

	@Override
	public void configureMessageBroker(MessageBrokerRegistry registry) {
		registry.enableSimpleBroker("/topic", "/queue")
			.setHeartbeatValue(HEARTBEAT_MS)
			.setTaskScheduler(this.messageBrokerTaskScheduler);
		registry.setApplicationDestinationPrefixes("/app");
		registry.setUserDestinationPrefix("/user");
		// Kênh ra dùng nhiều luồng; giữ thứ tự để tin nhắn của cùng một phiên tới client đúng thứ tự đã phát.
		registry.setPreservePublishOrder(true);
	}

	@Override
	public void configureClientInboundChannel(ChannelRegistration registration) {
		registration.interceptors(this.inboundInterceptor);
	}

	@Override
	public void configureClientOutboundChannel(ChannelRegistration registration) {
		registration.interceptors(this.outboundInterceptor);
	}

	@Override
	public boolean configureMessageConverters(List<MessageConverter> messageConverters) {
		DefaultContentTypeResolver resolver = new DefaultContentTypeResolver();
		resolver.setDefaultMimeType(MimeTypeUtils.APPLICATION_JSON);
		JacksonJsonMessageConverter jsonConverter = new JacksonJsonMessageConverter(this.jsonMapper);
		jsonConverter.setContentTypeResolver(resolver);

		messageConverters.add(new StringMessageConverter());
		messageConverters.add(new ByteArrayMessageConverter());
		messageConverters.add(jsonConverter);
		return false;
	}

}
