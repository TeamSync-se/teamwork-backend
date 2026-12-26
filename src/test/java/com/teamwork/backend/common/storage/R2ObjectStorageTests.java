package com.teamwork.backend.common.storage;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.config.StorageProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.InputStreamSource;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class R2ObjectStorageTests {

	private static final int PAYLOAD_SIZE = 200 * 1024;
	private static final String CONTENT_TYPE = "image/png";

	@TempDir
	private Path tempDir;

	private HttpServer server;
	private S3Client client;
	private R2ObjectStorage storage;
	private byte[] payload;
	private Path payloadFile;

	@BeforeEach
	void setUp() throws IOException {
		this.payload = new byte[PAYLOAD_SIZE];
		new Random(42).nextBytes(this.payload);
		this.payloadFile = this.tempDir.resolve("avatar.bin");
		Files.write(this.payloadFile, this.payload);

		this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		this.server.start();
		URI endpoint = URI.create("http://127.0.0.1:" + this.server.getAddress().getPort());

		this.client = S3Client.builder()
			.endpointOverride(endpoint)
			.region(Region.of("auto"))
			.credentialsProvider(StaticCredentialsProvider.create(
					AwsBasicCredentials.create("test-key", "test-secret")))
			.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true)
				.chunkedEncodingEnabled(false).build())
			.requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
			.build();
		this.storage = new R2ObjectStorage(this.client, null,
				new StorageProperties("acc", "test-key", "test-secret", "test-bucket"));
	}

	@AfterEach
	void tearDown() {
		if (this.client != null) {
			this.client.close();
		}
		if (this.server != null) {
			this.server.stop(0);
		}
	}

	@Test
	void putRetriesAfter503AndSucceeds() {
		List<byte[]> bodies = new ArrayList<>();
		List<String> contentTypes = new ArrayList<>();
		AtomicInteger attempts = new AtomicInteger();
		this.server.createContext("/", exchange -> {
			try (InputStream in = exchange.getRequestBody()) {
				bodies.add(in.readAllBytes());
			}
			contentTypes.add(exchange.getRequestHeaders().getFirst("Content-Type"));
			int status = attempts.getAndIncrement() == 0 ? 503 : 200;
			exchange.sendResponseHeaders(status, -1);
			exchange.close();
		});

		CountingInputStreamSource source = new CountingInputStreamSource(this.payloadFile);
		this.storage.put("avatars/1.png", source, PAYLOAD_SIZE, CONTENT_TYPE);

		assertThat(attempts.get()).isEqualTo(2);
		assertThat(bodies).hasSize(2);
		assertThat(bodies.get(1)).isEqualTo(this.payload);
		assertThat(contentTypes.get(1)).isEqualTo(CONTENT_TYPE);
		assertThat(source.opens()).isGreaterThanOrEqualTo(2);
		assertThat(source.closes()).isEqualTo(source.opens());
	}

	@Test
	void putThrowsExternalServiceErrorWhenServerAlwaysReturns500() {
		AtomicInteger attempts = new AtomicInteger();
		this.server.createContext("/", exchange -> {
			try (InputStream in = exchange.getRequestBody()) {
				in.readAllBytes();
			}
			attempts.incrementAndGet();
			exchange.sendResponseHeaders(500, -1);
			exchange.close();
		});

		CountingInputStreamSource source = new CountingInputStreamSource(this.payloadFile);
		assertThatThrownBy(() -> this.storage.put("avatars/1.png", source, PAYLOAD_SIZE, CONTENT_TYPE))
			.isInstanceOf(BusinessException.class)
			.extracting(ex -> ((BusinessException) ex).getErrorCode())
			.isEqualTo(CommonErrorCode.EXTERNAL_SERVICE_ERROR);

		assertThat(attempts.get()).isGreaterThan(1);
		assertThat(source.opens()).isGreaterThan(1);
		assertThat(source.closes()).isEqualTo(source.opens());
	}

	@Test
	void putThrowsExternalServiceErrorOn403XmlResponse() {
		byte[] xml = "<Error><Code>AccessDenied</Code><Message>Access Denied</Message></Error>"
			.getBytes(StandardCharsets.UTF_8);
		this.server.createContext("/", exchange -> {
			try (InputStream in = exchange.getRequestBody()) {
				in.readAllBytes();
			}
			exchange.getResponseHeaders().set("Content-Type", "application/xml");
			exchange.sendResponseHeaders(403, xml.length);
			exchange.getResponseBody().write(xml);
			exchange.close();
		});

		CountingInputStreamSource source = new CountingInputStreamSource(this.payloadFile);
		assertThatThrownBy(() -> this.storage.put("avatars/1.png", source, PAYLOAD_SIZE, CONTENT_TYPE))
			.isInstanceOf(BusinessException.class)
			.extracting(ex -> ((BusinessException) ex).getErrorCode())
			.isEqualTo(CommonErrorCode.EXTERNAL_SERVICE_ERROR);

		assertThat(source.opens()).isGreaterThanOrEqualTo(1);
		assertThat(source.closes()).isEqualTo(source.opens());
	}

	@Test
	void putThrowsExternalServiceUnavailableWhenServerStopped() {
		this.server.stop(0);

		CountingInputStreamSource source = new CountingInputStreamSource(this.payloadFile);
		assertThatThrownBy(() -> this.storage.put("avatars/1.png", source, PAYLOAD_SIZE, CONTENT_TYPE))
			.isInstanceOf(BusinessException.class)
			.extracting(ex -> ((BusinessException) ex).getErrorCode())
			.isEqualTo(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);

		assertThat(source.opens()).isGreaterThanOrEqualTo(1);
		assertThat(source.closes()).isEqualTo(source.opens());
	}

	/** Đếm số lần mở và đóng luồng từ tệp tạm để chắc chắn không rò rỉ tài nguyên. */
	private static final class CountingInputStreamSource implements InputStreamSource {

		private final Path file;
		private final AtomicInteger openCount = new AtomicInteger();
		private final AtomicInteger closeCount = new AtomicInteger();

		private CountingInputStreamSource(Path file) {
			this.file = file;
		}

		@Override
		public InputStream getInputStream() throws IOException {
			InputStream delegate = Files.newInputStream(this.file);
			this.openCount.incrementAndGet();
			return new FilterInputStream(delegate) {
				private boolean closed;

				@Override
				public void close() throws IOException {
					if (!this.closed) {
						this.closed = true;
						CountingInputStreamSource.this.closeCount.incrementAndGet();
					}
					super.close();
				}
			};
		}

		private int opens() {
			return this.openCount.get();
		}

		private int closes() {
			return this.closeCount.get();
		}

	}

}
