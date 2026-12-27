package com.teamwork.backend.notification.webpush;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.interfaces.ECPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.TrustManagerFactory;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import com.teamwork.backend.notification.NotificationTargetType;
import com.teamwork.backend.notification.NotificationType;
import nl.martijndwars.webpush.HttpEce;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

class WebPushTransportTests {

	private static final String HOST = "push.example.test";

	private static final String SLOW_DNS_HOST = "delayed.push.example.test";

	private static final Instant NOW = Instant.parse("2026-12-27T01:00:00Z");

	private static final AtomicReference<Request> RECEIVED = new AtomicReference<>();

	private static final AtomicInteger REDIRECT_HITS = new AtomicInteger();

	private static final AtomicInteger INVALID_NETWORK_HITS = new AtomicInteger();

	private static final CountDownLatch LATE_DNS_REQUEST = new CountDownLatch(1);

	private static HttpsServer server;

	private static SSLContext tls;

	@BeforeAll
	static void startProvider(@TempDir Path directory) throws Exception {
		Path keystore = directory.resolve("provider-test.p12");
		String executable = System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool";
		Path keytool = Path.of(System.getProperty("java.home"), "bin", executable);
		Process keygen = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "provider",
				"-keyalg", "EC", "-storetype", "PKCS12", "-keystore", keystore.toString(), "-storepass", "test-only",
				"-dname", "CN=" + HOST, "-ext", "SAN=dns:" + HOST + ",dns:" + SLOW_DNS_HOST, "-validity", "2", "-noprompt")
			.redirectErrorStream(true).start();
		if (!keygen.waitFor(15, TimeUnit.SECONDS)) {
			keygen.destroyForcibly();
			throw new IOException("Tạo chứng chỉ dịch vụ Push giả lập quá thời gian");
		}
		assertThat(keygen.exitValue()).as(new String(keygen.getInputStream().readAllBytes(), StandardCharsets.UTF_8)).isZero();

		KeyStore keys = KeyStore.getInstance("PKCS12");
		char[] password = "test-only".toCharArray();
		try (var input = Files.newInputStream(keystore)) {
			keys.load(input, password);
		}
		KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
		managers.init(keys, password);
		TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		trust.init(keys);
		tls = SSLContext.getInstance("TLS");
		tls.init(managers.getKeyManagers(), trust.getTrustManagers(), null);

		server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.setHttpsConfigurator(new HttpsConfigurator(tls));
		server.createContext("/Wp/", exchange -> {
			try (exchange) {
				RECEIVED.set(new Request(exchange.getRequestURI().toString(),
						exchange.getRequestHeaders().getFirst("Authorization"),
						exchange.getRequestHeaders().getFirst("TTL"),
						exchange.getRequestHeaders().getFirst("Content-Encoding"),
						exchange.getRequestBody().readAllBytes()));
				exchange.sendResponseHeaders(201, -1);
			}
		});
		server.createContext("/redirect", exchange -> {
			try (exchange) {
				exchange.getResponseHeaders().set("Location", uri(HOST, "/redirect-target").toString());
				exchange.sendResponseHeaders(307, -1);
			}
		});
		server.createContext("/redirect-target", exchange -> {
			try (exchange) {
				REDIRECT_HITS.incrementAndGet();
				exchange.sendResponseHeaders(200, -1);
			}
		});
		server.createContext("/non-public", exchange -> {
			try (exchange) {
				INVALID_NETWORK_HITS.incrementAndGet();
				exchange.sendResponseHeaders(200, -1);
			}
		});
		server.createContext("/dns-late", exchange -> {
			try (exchange) {
				LATE_DNS_REQUEST.countDown();
				exchange.sendResponseHeaders(201, -1);
			}
		});
		server.createContext("/slow", exchange -> {
			try (exchange) {
				try {
					Thread.sleep(900);
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
				}
				exchange.sendResponseHeaders(200, -1);
			}
		});
		server.start();
	}

	@AfterAll
	static void stopProvider() {
		if (server != null) {
			server.stop(0);
		}
	}

	@Test
	void usesVapidAndEncryptedPayloadOverTlsWithoutChangingRawPathOrQuery() throws Exception {
		URI destination = uri(HOST, "/Wp/%2Fid?z=%3f&a=AbC");
		WebPushSettings settings = new WebPushSettings(true, WebPushTestKeys.PUBLIC, WebPushTestKeys.VAPID,
				"mailto:push@example.test", List.of(HOST), Duration.ofSeconds(3), 267);
		try (WebPushTransport transport = transport(localDns(), settings.timeout())) {
			var sender = new WebPushSender(settings, transport, JsonMapper.builder().build(), Clock.fixed(NOW, ZoneOffset.UTC));
			var endpoint = new WebPushEndpointPolicy.Endpoint(destination, HOST, "unused-identity-test");
			var subscription = new WebPushSubscriptionRepository.Delivery(destination.toString(),
					WebPushTestKeys.BROWSER_PUBLIC, WebPushTestKeys.AUTH);
			var message = new WebPushMessage(1L, 2L, NotificationType.TASK_UPDATED, NotificationTargetType.TASK,
					3L, "payload giả lập", NOW);
			assertThat(sender.send(endpoint, subscription, message)).isEqualTo(201);
		}
		Request request = RECEIVED.get();
		assertThat(request.path()).isEqualTo("/Wp/%2Fid?z=%3f&a=AbC");
		assertThat(request.ttl()).isEqualTo("267");
		assertThat(request.encoding()).isEqualTo("aes128gcm");
		assertThat(request.authorization()).startsWith("vapid t=").endsWith(", k=" + WebPushTestKeys.PUBLIC);
		SignedJWT jwt = SignedJWT.parse(request.authorization().substring("vapid t=".length(),
				request.authorization().indexOf(", k=")));
		assertThat(jwt.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
		assertThat(jwt.verify(new ECDSAVerifier((ECPublicKey) WebPushTestKeys.VAPID.getPublic()))).isTrue();
		assertThat(jwt.getJWTClaimsSet().getAudience()).containsExactly("https://" + HOST);
		assertThat(jwt.getJWTClaimsSet().getSubject()).isEqualTo("mailto:push@example.test");
		var header = new HttpEce().parseHeader(request.body());
		assertThat(header[0]).hasSize(16);
		assertThat(header[2]).hasSize(65);
		assertThat(header[3]).isNotEmpty();
		assertThat(new String(request.body(), StandardCharsets.UTF_8)).doesNotContain("payload giả lập");
	}

	@Test
	void doesNotFollowRedirects() throws Exception {
		try (WebPushTransport transport = transport(localDns(), Duration.ofSeconds(3))) {
			assertThat(transport.post(uri(HOST, "/redirect"), new byte[] { 1 }, "vapid fake", 300))
				.isEqualTo(307);
			assertThat(REDIRECT_HITS.get()).isZero();
		}
	}

	@Test
	void checksDnsAtConnectionAndRejectsNonPublicDestinations() {
		var policy = new WebPushEndpointPolicy(List.of(HOST), localDns());
		try (WebPushTransport transport = transport(policy, Duration.ofSeconds(3))) {
			assertThatThrownBy(() -> transport.post(uri(HOST, "/non-public"), new byte[] { 1 }, "vapid fake", 300))
				.isInstanceOf(ExecutionException.class).hasRootCauseInstanceOf(java.net.UnknownHostException.class);
			assertThat(INVALID_NETWORK_HITS.get()).isZero();
		}
	}

	@Test
	void verifiesTlsHostnameAndBoundsTheTimeWaitingForResponse() throws Exception {
		try (WebPushTransport transport = transport(localDns(), Duration.ofSeconds(3))) {
			assertThatThrownBy(() -> transport.post(uri("another.example.test", "/Wp/id"), new byte[] { 1 }, "vapid fake", 300))
				.isInstanceOf(ExecutionException.class).hasCauseInstanceOf(SSLException.class);
		}
		try (WebPushTransport transport = transport(localDns(), Duration.ofMillis(400))) {
			assertThat(transport.post(uri(HOST, "/Wp/warm"), new byte[] { 1 }, "vapid fake", 300)).isEqualTo(201);
			assertThatThrownBy(() -> transport.post(uri(HOST, "/slow"), new byte[] { 1 }, "vapid fake", 300))
				.satisfiesAnyOf(
					error -> assertThat(error).isInstanceOf(TimeoutException.class),
					error -> assertThat(error).isInstanceOf(ExecutionException.class)
						.hasRootCauseInstanceOf(java.net.SocketTimeoutException.class));
		}
	}

	@Test
	void boundsSlowDnsWithoutSendingLateOrBlockingAnotherDestination() throws Exception {
		var enteredDns = new CountDownLatch(1);
		var releaseDns = new CountDownLatch(1);
		var finishedDns = new CountDownLatch(1);
		DnsResolver local = localDns();
		DnsResolver delayed = new DnsResolver() {
			@Override
			public InetAddress[] resolve(String host) throws java.net.UnknownHostException {
				if (SLOW_DNS_HOST.equals(host)) {
					enteredDns.countDown();
					try {
						// Giả lập DNS hệ điều hành không hủy được bằng ngắt luồng.
						releaseDns.await(3, TimeUnit.SECONDS);
					}
					catch (InterruptedException ex) {
						try {
							releaseDns.await(3, TimeUnit.SECONDS);
						}
						catch (InterruptedException interruptedAgain) {
							Thread.currentThread().interrupt();
						}
					}
					finally {
						finishedDns.countDown();
					}
				}
				return local.resolve(host);
			}

			@Override
			public String resolveCanonicalHostname(String host) {
				return host;
			}
		};

		var strategy = ClientTlsStrategyBuilder.create().setSslContext(tls).buildAsync();
		try (var callers = Executors.newVirtualThreadPerTaskExecutor();
				var transport = new WebPushTransport(delayed, Duration.ofMillis(700), 2, strategy)) {
			assertThat(transport.post(uri(HOST, "/Wp/warm"), new byte[] { 1 }, "vapid fake", 300)).isEqualTo(201);
			var stalled = callers.submit(() -> transport.post(
					uri(SLOW_DNS_HOST, "/dns-late"), new byte[] { 1 }, "vapid fake", 300));
			try {
				assertThat(enteredDns.await(2, TimeUnit.SECONDS)).isTrue();
				assertThatThrownBy(() -> stalled.get(2, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
					.hasCauseInstanceOf(TimeoutException.class);
				assertThat(finishedDns.getCount()).isEqualTo(1);
				assertThat(transport.post(uri(HOST, "/Wp/healthy"), new byte[] { 1 }, "vapid fake", 300)).isEqualTo(201);
			}
			finally {
				releaseDns.countDown();
			}
			assertThat(finishedDns.await(2, TimeUnit.SECONDS)).isTrue();
			assertThat(LATE_DNS_REQUEST.await(500, TimeUnit.MILLISECONDS)).isFalse();
		}
	}

	private static WebPushTransport transport(DnsResolver dns, Duration timeout) {
		var strategy = ClientTlsStrategyBuilder.create().setSslContext(tls).buildAsync();
		return new WebPushTransport(dns, timeout, 1, strategy);
	}

	private static URI uri(String host, String path) {
		return URI.create("https://" + host + ":" + server.getAddress().getPort() + path);
	}

	private static DnsResolver localDns() {
		return new DnsResolver() {
			@Override
			public InetAddress[] resolve(String host) throws java.net.UnknownHostException {
				return new InetAddress[] { InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 }) };
			}

			@Override
			public String resolveCanonicalHostname(String host) {
				return host;
			}
		};
	}

	private record Request(String path, String authorization, String ttl, String encoding, byte[] body) {
	}

}
