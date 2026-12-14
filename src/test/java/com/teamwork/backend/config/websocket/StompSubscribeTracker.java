package com.teamwork.backend.config.websocket;

import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.simp.user.UserDestinationMessageHandler;
import org.springframework.messaging.support.AbstractSubscribableChannel;
import org.springframework.messaging.support.ExecutorChannelInterceptor;

/**
 * Bộ theo dõi khung {@code SUBSCRIBE} sau khi handler đích xử lý xong trên {@code clientInboundChannel},
 * giúp test chờ đúng thời điểm broker đã đăng ký subscription trước khi phát tin.
 */
public class StompSubscribeTracker implements ExecutorChannelInterceptor {

	private final BlockingQueue<String> destinations = new LinkedBlockingQueue<>();

	@Override
	public void afterMessageHandled(Message<?> message, MessageChannel channel, MessageHandler handler, Exception ex) {
		if (ex != null) {
			return;
		}
		SimpMessageHeaderAccessor accessor = SimpMessageHeaderAccessor.wrap(message);
		if (accessor.getMessageType() != SimpMessageType.SUBSCRIBE) {
			return;
		}
		String destination = accessor.getDestination();
		if (destination == null) {
			return;
		}
		boolean brokerHandled = handler instanceof SimpleBrokerMessageHandler
				&& (destination.startsWith("/topic/") || destination.startsWith("/queue/"));
		// brokerChannel mặc định không có executor nên UserDestinationMessageHandler chuyển tiếp đồng bộ tới broker.
		boolean userHandled = handler instanceof UserDestinationMessageHandler
				&& destination.startsWith("/user/");
		if (brokerHandled || userHandled) {
			this.destinations.add(destination);
		}
	}

	/**
	 * Chờ destination của khung {@code SUBSCRIBE} tiếp theo được xử lý xong.
	 */
	public String awaitNext(Duration timeout) throws InterruptedException {
		return this.destinations.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
	}

	/**
	 * Xóa hàng đợi các destination còn tồn giữa các test case.
	 */
	public void clear() {
		this.destinations.clear();
	}

	@TestConfiguration
	public static class Config {

		@Bean
		public StompSubscribeTracker stompSubscribeTracker(
				@Qualifier("clientInboundChannel") AbstractSubscribableChannel clientInboundChannel) {
			StompSubscribeTracker tracker = new StompSubscribeTracker();
			clientInboundChannel.addInterceptor(tracker);
			return tracker;
		}

	}

}
