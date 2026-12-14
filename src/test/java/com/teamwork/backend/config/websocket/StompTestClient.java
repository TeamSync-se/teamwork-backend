package com.teamwork.backend.config.websocket;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.springframework.messaging.converter.StringMessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * Tiện ích tạo kết nối {@link WebSocketStompClient} trong test tích hợp STOMP và dọn các phiên mở khi kết thúc.
 */
public class StompTestClient {

	public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);

	private final String wsUrl;

	private final String origin;

	private final ThreadPoolTaskScheduler scheduler;

	private final WebSocketStompClient stompClient;

	private final List<StompSession> openSessions = new ArrayList<>();

	public StompTestClient(int port, String origin) {
		this.wsUrl = "ws://localhost:" + port + "/ws";
		this.origin = origin;
		this.scheduler = new ThreadPoolTaskScheduler();
		this.scheduler.setPoolSize(1);
		this.scheduler.setThreadNamePrefix("stomp-test-client-");
		this.scheduler.initialize();

		StringMessageConverter converter = new StringMessageConverter(StandardCharsets.UTF_8);
		// Chấp nhận mọi content-type (application/json, text/plain...) để đọc nguyên văn khung MESSAGE UTF-8.
		converter.setContentTypeResolver(null);

		this.stompClient = new WebSocketStompClient(new StandardWebSocketClient());
		this.stompClient.setMessageConverter(converter);
		this.stompClient.setTaskScheduler(this.scheduler);
		this.stompClient.setDefaultHeartbeat(new long[] { 10000L, 10000L });
	}

	public StompSession connect(String accessToken) throws Exception {
		StompHeaders connectHeaders = new StompHeaders();
		connectHeaders.add("Authorization", "Bearer " + accessToken);
		WebSocketHttpHeaders httpHeaders = new WebSocketHttpHeaders();
		httpHeaders.setOrigin(this.origin);

		BlockingQueue<StompHeaders> connected = new LinkedBlockingQueue<>();
		StompSession session = this.stompClient.connectAsync(this.wsUrl, httpHeaders, connectHeaders,
				new StompSessionHandlerAdapter() {
					@Override
					public void afterConnected(StompSession s, StompHeaders headers) {
						connected.add(headers);
					}

					@Override
					public void handleException(StompSession s, StompCommand command, StompHeaders headers,
							byte[] payload, Throwable exception) {
						exception.printStackTrace();
					}

					@Override
					public void handleTransportError(StompSession s, Throwable exception) {
						exception.printStackTrace();
					}
				})
			.get(DEFAULT_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
		this.openSessions.add(session);
		assertThat(connected.poll(DEFAULT_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)).isNotNull();
		return session;
	}

	public BlockingQueue<String> subscribe(StompSession session, String destination) {
		BlockingQueue<String> queue = new LinkedBlockingQueue<>();
		session.subscribe(destination, new StompFrameHandler() {
			@Override
			public Type getPayloadType(StompHeaders headers) {
				return String.class;
			}

			@Override
			public void handleFrame(StompHeaders headers, Object payload) {
				if (payload != null) {
					queue.add(payload.toString());
				}
			}
		});
		return queue;
	}

	public void close() {
		for (StompSession session : this.openSessions) {
			try {
				if (session.isConnected()) {
					session.disconnect();
				}
			}
			catch (RuntimeException ex) {
				// Phiên có thể đã bị server đóng sau khung ERROR; bỏ qua để không làm gián đoạn bước dọn dữ liệu.
			}
		}
		this.openSessions.clear();
		this.scheduler.shutdown();
	}

}
