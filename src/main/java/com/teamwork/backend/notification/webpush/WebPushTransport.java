package com.teamwork.backend.notification.webpush;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.ChainElement;
import org.apache.hc.client5.http.impl.async.CloseableHttpAsyncClient;
import org.apache.hc.client5.http.impl.async.HttpAsyncClients;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.client5.http.protocol.HttpClientContext;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.Message;
import org.apache.hc.core5.http.Method;
import org.apache.hc.core5.http.message.BasicHttpRequest;
import org.apache.hc.core5.http.nio.entity.BasicAsyncEntityProducer;
import org.apache.hc.core5.http.nio.entity.DiscardingEntityConsumer;
import org.apache.hc.core5.http.nio.support.BasicRequestProducer;
import org.apache.hc.core5.http.nio.support.BasicResponseConsumer;
import org.apache.hc.core5.http.nio.ssl.TlsStrategy;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.util.Timeout;

final class WebPushTransport implements AutoCloseable {

	private static final String DEADLINE = "teamwork.web-push.deadline";

	private final CloseableHttpAsyncClient client;

	private final ThreadPoolExecutor requests;

	private final long timeoutNanos;

	WebPushTransport(DnsResolver dns, Duration timeout, int workers, TlsStrategy tls) {
		long timeoutMillis = timeout.toMillis();
		this.timeoutNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
		Timeout limit = Timeout.ofMilliseconds(timeoutMillis);
		// Apache có thể phân giải DNS đồng bộ khi mở kết nối. Cách ly bước đó khỏi worker giao nhận.
		this.requests = new ThreadPoolExecutor(workers, workers, 0, TimeUnit.MILLISECONDS,
				new ArrayBlockingQueue<>(workers), Thread.ofPlatform().daemon().name("web-push-http-", 0).factory());
		var connections = PoolingAsyncClientConnectionManagerBuilder.create()
			.setDnsResolver(dns)
			.setMaxConnTotal(workers)
			.setMaxConnPerRoute(workers)
			.setDefaultConnectionConfig(ConnectionConfig.custom()
				.setConnectTimeout(limit).setSocketTimeout(limit).build());
		if (tls != null) {
			connections.setTlsStrategy(tls);
		}
		this.client = HttpAsyncClients.custom()
			.setConnectionManager(connections.build())
			.setDefaultRequestConfig(RequestConfig.custom()
				.setConnectionRequestTimeout(limit).setResponseTimeout(limit).build())
			.addExecInterceptorBefore(ChainElement.MAIN_TRANSPORT.name(), "webPushDeadline",
				(request, entity, scope, chain, callback) -> {
					var deadline = (AtomicLong) scope.clientContext.getAttribute(DEADLINE);
					// DNS hệ điều hành có thể phớt lờ ngắt luồng. Không bắt đầu POST sau khi hết hạn.
					if (deadline.get() - System.nanoTime() <= 0) {
						throw new SocketTimeoutException("Đã hết thời gian gửi Web Push");
					}
					chain.proceed(request, entity, scope, callback);
				})
			.disableRedirectHandling()
			.disableAutomaticRetries()
			.disableCookieManagement()
			.disableAuthCaching()
			.build();
		this.client.start();
	}

	int post(URI endpoint, byte[] ciphertext, String authorization, int ttlSeconds)
			throws InterruptedException, ExecutionException, TimeoutException {
		AtomicLong deadline = new AtomicLong(System.nanoTime() + this.timeoutNanos);
		FutureTask<Integer> attempt = new FutureTask<>(
				() -> execute(endpoint, ciphertext, authorization, ttlSeconds, deadline));
		this.requests.execute(attempt);
		try {
			return attempt.get(remainingNanos(deadline.get()), TimeUnit.NANOSECONDS);
		}
		catch (InterruptedException | TimeoutException ex) {
			deadline.set(System.nanoTime());
			attempt.cancel(true);
			this.requests.remove(attempt);
			throw ex;
		}
		catch (ExecutionException ex) {
			if (ex.getCause() instanceof TimeoutException timeout) {
				throw timeout;
			}
			if (ex.getCause() instanceof ExecutionException exchange) {
				throw exchange;
			}
			throw ex;
		}
	}

	private int execute(URI endpoint, byte[] ciphertext, String authorization, int ttlSeconds, AtomicLong deadline)
			throws InterruptedException, ExecutionException, TimeoutException {
		BasicHttpRequest request = new BasicHttpRequest(Method.POST, endpoint);
		request.setHeader("Authorization", authorization);
		request.setHeader("Content-Encoding", "aes128gcm");
		request.setHeader("TTL", Integer.toString(ttlSeconds));
		var producer = new BasicRequestProducer(request,
				new BasicAsyncEntityProducer(ciphertext, ContentType.APPLICATION_OCTET_STREAM));
		var response = new BasicResponseConsumer<Void>(new DiscardingEntityConsumer<>());
		var context = HttpClientContext.create();
		context.setAttribute(DEADLINE, deadline);
		remainingNanos(deadline.get());
		Future<Message<HttpResponse, Void>> result = this.client.execute(producer, response, context, null);
		try {
			return result.get(remainingNanos(deadline.get()), TimeUnit.NANOSECONDS).getHead().getCode();
		}
		catch (InterruptedException | TimeoutException ex) {
			result.cancel(true);
			throw ex;
		}

	}

	private static long remainingNanos(long deadline) throws TimeoutException {
		long remaining = deadline - System.nanoTime();
		if (remaining <= 0) {
			throw new TimeoutException("Đã hết thời gian gửi Web Push");
		}
		return remaining;
	}

	@Override
	public void close() {
		this.requests.shutdownNow();
		this.client.close(CloseMode.IMMEDIATE);
	}

}
