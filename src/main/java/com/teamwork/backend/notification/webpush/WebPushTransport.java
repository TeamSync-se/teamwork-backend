package com.teamwork.backend.notification.webpush;

import java.net.URI;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.async.CloseableHttpAsyncClient;
import org.apache.hc.client5.http.impl.async.HttpAsyncClients;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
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

	private final CloseableHttpAsyncClient client;

	private final long timeoutMillis;

	WebPushTransport(DnsResolver dns, Duration timeout, int workers, TlsStrategy tls) {
		this.timeoutMillis = timeout.toMillis();
		Timeout limit = Timeout.ofMilliseconds(this.timeoutMillis);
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
			.disableRedirectHandling()
			.disableAutomaticRetries()
			.disableCookieManagement()
			.disableAuthCaching()
			.build();
		this.client.start();
	}

	int post(URI endpoint, byte[] ciphertext, String authorization, int ttlSeconds)
			throws InterruptedException, ExecutionException, TimeoutException {
		BasicHttpRequest request = new BasicHttpRequest(Method.POST, endpoint);
		request.setHeader("Authorization", authorization);
		request.setHeader("Content-Encoding", "aes128gcm");
		request.setHeader("TTL", Integer.toString(ttlSeconds));
		var producer = new BasicRequestProducer(request,
				new BasicAsyncEntityProducer(ciphertext, ContentType.APPLICATION_OCTET_STREAM));
		var response = new BasicResponseConsumer<Void>(new DiscardingEntityConsumer<>());
		Future<Message<HttpResponse, Void>> result = this.client.execute(producer, response, null);
		try {
			return result.get(this.timeoutMillis, TimeUnit.MILLISECONDS).getHead().getCode();
		}
		catch (InterruptedException | TimeoutException ex) {
			result.cancel(true);
			throw ex;
		}
	}

	@Override
	public void close() {
		this.client.close(CloseMode.IMMEDIATE);
	}

}
