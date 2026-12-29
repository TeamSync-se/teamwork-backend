package com.teamwork.backend.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.common.storage.ObjectStorage;
import com.teamwork.backend.user.dto.UpdateUserRequest;
import com.teamwork.backend.user.dto.UserResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AvatarControllerTests {

	private static final String AVATAR_PATH = "/api/users/me/avatar";
	private static final String ME_PATH = "/api/users/me";
	private static final int MAX_BYTES = 5 * 1024 * 1024;
	private static final byte[] JPEG_BYTES = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10 };
	private static final byte[] PNG_BYTES = { (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00 };
	private static final String WRONG_TYPE_MESSAGE = "Ảnh đại diện phải là tệp JPG hoặc PNG";

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired JwtTokenService tokens;
	@Autowired JwtEncoder jwtEncoder;
	@Autowired UserRepository users;
	@Autowired UserService userService;
	@Autowired AvatarService avatarService;
	@Autowired ObjectStorage storage;
	@Autowired PlatformTransactionManager transactionManager;
	@MockitoBean S3Client r2;

	private final Map<String, StoredObject> objects = new ConcurrentHashMap<>();
	private final ExecutorService executor = Executors.newFixedThreadPool(2);
	private User userA;
	private User userB;

	@BeforeEach
	void setUp() {
		this.objects.clear();
		this.users.deleteAllInBatch();
		this.userA = this.users.save(new User("Nguyễn Văn A", "a69@example.com", "$2a$10$hashA"));
		this.userB = this.users.save(new User("Trần Thị B", "b69@example.com", "$2a$10$hashB"));

		when(this.r2.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenAnswer(invocation -> {
			PutObjectRequest put = invocation.getArgument(0);
			RequestBody body = invocation.getArgument(1);
			assertThat(put.bucket()).isEqualTo("test-bucket");
			try (var input = body.contentStreamProvider().newStream()) {
				this.objects.put(put.key(), new StoredObject(input.readAllBytes(), put.contentType()));
			}
			return PutObjectResponse.builder().build();
		});
		when(this.r2.deleteObject(any(DeleteObjectRequest.class))).thenAnswer(invocation -> {
			DeleteObjectRequest delete = invocation.getArgument(0);
			assertThat(delete.bucket()).isEqualTo("test-bucket");
			this.objects.remove(delete.key());
			return DeleteObjectResponse.builder().build();
		});
	}

	@AfterEach
	void tearDown() throws InterruptedException {
		this.executor.shutdownNow();
		this.executor.awaitTermination(10, TimeUnit.SECONDS);
		this.users.deleteAllInBatch();
	}

	@Test
	void setsJpegAndPngIgnoringNameAndClientContentType() throws Exception {
		verifyUpload(JPEG_BYTES, "anh.png", "image/png", "image/jpeg");
		verifyUpload(PNG_BYTES, "anh.jpg", "image/jpeg", "image/png");
	}

	private void verifyUpload(byte[] bytes, String filename, String clientType, String expectedType) throws Exception {
		MvcResult postResult = this.mvc
			.perform(upload(this.userA).file(new MockMultipartFile("file", filename, clientType, bytes)))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.*", hasSize(5)))
			.andExpect(jsonPath("$.avatarKey").doesNotExist())
			.andReturn();

		String key = dbAvatarKey(this.userA);
		assertThat(key).startsWith("avatars/");
		StoredObject stored = this.objects.get(key);
		assertThat(stored.bytes()).isEqualTo(bytes);
		assertThat(stored.contentType()).isEqualTo(expectedType);

		String avatarUrl = JsonPath.read(postResult.getResponse().getContentAsString(), "$.avatarUrl");
		assertSignedUrlMatchesKey(avatarUrl, key);

		MvcResult getResult = this.mvc.perform(get(ME_PATH).header(AUTHORIZATION, bearer(this.userA)))
			.andExpect(status().isOk())
			.andReturn();
		assertSignedUrlMatchesKey(JsonPath.read(getResult.getResponse().getContentAsString(), "$.avatarUrl"), key);

		MvcResult patchResult = this.mvc
			.perform(patch(ME_PATH).header(AUTHORIZATION, bearer(this.userA))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"fullName\": \"Nguyễn Văn A\"}"))
			.andExpect(status().isOk())
			.andReturn();
		assertSignedUrlMatchesKey(JsonPath.read(patchResult.getResponse().getContentAsString(), "$.avatarUrl"), key);
	}

	@Test
	void replaceAndRemoveManageStoredObjectsAndDatabase() throws Exception {
		this.mvc.perform(upload(this.userA).file(jpegFile(JPEG_BYTES))).andExpect(status().isOk());
		String firstKey = dbAvatarKey(this.userA);

		this.mvc.perform(upload(this.userA).file(pngFile(PNG_BYTES))).andExpect(status().isOk());
		String secondKey = dbAvatarKey(this.userA);
		assertThat(secondKey).isNotEqualTo(firstKey);
		assertThat(this.objects).containsOnlyKeys(secondKey);

		this.mvc.perform(delete(AVATAR_PATH).header(AUTHORIZATION, bearer(this.userA)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.*", hasSize(5)))
			.andExpect(jsonPath("$.avatarUrl").value(nullValue()));
		assertThat(dbAvatarKey(this.userA)).isNull();
		assertThat(this.objects).isEmpty();

		this.mvc.perform(get(ME_PATH).header(AUTHORIZATION, bearer(this.userA)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.avatarUrl").value(nullValue()));
	}

	@Test
	void removeWithoutAvatarSucceedsWithoutCallingR2() throws Exception {
		this.mvc.perform(delete(AVATAR_PATH).header(AUTHORIZATION, bearer(this.userA)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.avatarUrl").value(nullValue()));
		verifyNoInteractions(this.r2);
	}

	@Test
	void deletingOldObjectFailureStillSucceedsOnReplaceAndRemove() throws Exception {
		this.mvc.perform(upload(this.userA).file(jpegFile(JPEG_BYTES))).andExpect(status().isOk());
		String firstKey = dbAvatarKey(this.userA);

		doThrow(S3Exception.builder().statusCode(500).message("s3").build(),
				SdkClientException.create("sdk"))
			.when(this.r2)
			.deleteObject(any(DeleteObjectRequest.class));

		this.mvc.perform(upload(this.userA).file(pngFile(PNG_BYTES))).andExpect(status().isOk());
		String secondKey = dbAvatarKey(this.userA);
		assertThat(secondKey).isNotEqualTo(firstKey);

		this.mvc.perform(delete(AVATAR_PATH).header(AUTHORIZATION, bearer(this.userA)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.avatarUrl").value(nullValue()));
		assertThat(dbAvatarKey(this.userA)).isNull();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidUploads")
	void invalidFileKeepsExistingAvatarUnchanged(String scenario, MockMultipartFile[] files, String expectedMessage)
			throws Exception {
		this.mvc.perform(upload(this.userA).file(jpegFile(JPEG_BYTES))).andExpect(status().isOk());
		String existingKey = dbAvatarKey(this.userA);
		reset(this.r2);

		MockMultipartHttpServletRequestBuilder request = upload(this.userA);
		for (MockMultipartFile part : files) {
			request.file(part);
		}
		ResultActions result = problem(request, 400, "VALIDATION_ERROR")
			.andExpect(jsonPath("$.errors[0].field").value("file"));
		if (expectedMessage != null) {
			result.andExpect(jsonPath("$.errors[0].message").value(expectedMessage));
		}

		verify(this.r2, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
		assertThat(dbAvatarKey(this.userA)).isEqualTo(existingKey);
		assertThat(this.objects).containsOnlyKeys(existingKey);
		assertThat(this.objects.get(existingKey).bytes()).isEqualTo(JPEG_BYTES);
	}

	static Stream<Arguments> invalidUploads() {
		byte[] truncatedPng = { (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A };
		byte[] gif = "GIF89a...".getBytes();
		byte[] svg = "<svg></svg>".getBytes();
		byte[] webp = new byte[] { 'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P' };
		return Stream.of(
				Arguments.of("thiếu part file", new MockMultipartFile[0], null),
				Arguments.of("tệp rỗng", new MockMultipartFile[] { jpegFile(new byte[0]) }, null),
				Arguments.of("hai part file", new MockMultipartFile[] { jpegFile(JPEG_BYTES), pngFile(PNG_BYTES) }, null),
				Arguments.of("thêm part khác",
						new MockMultipartFile[] { jpegFile(JPEG_BYTES),
								new MockMultipartFile("extra", "a.jpg", "image/jpeg", JPEG_BYTES) },
						null),
				Arguments.of("GIF", new MockMultipartFile[] { new MockMultipartFile("file", "a.gif", "image/gif", gif) },
						WRONG_TYPE_MESSAGE),
				Arguments.of("SVG",
						new MockMultipartFile[] { new MockMultipartFile("file", "a.svg", "image/svg+xml", svg) },
						WRONG_TYPE_MESSAGE),
				Arguments.of("WebP",
						new MockMultipartFile[] { new MockMultipartFile("file", "a.webp", "image/webp", webp) },
						WRONG_TYPE_MESSAGE),
				Arguments.of("GIF đặt tên .png",
						new MockMultipartFile[] { new MockMultipartFile("file", "a.png", "image/png", gif) },
						WRONG_TYPE_MESSAGE),
				Arguments.of("PNG bị cắt ngắn",
						new MockMultipartFile[] { new MockMultipartFile("file", "a.png", "image/png", truncatedPng) },
						WRONG_TYPE_MESSAGE));
	}

	@Test
	void enforcesMaxSizeBoundaryOf5MiB() throws Exception {
		byte[] exact = new byte[MAX_BYTES];
		System.arraycopy(JPEG_BYTES, 0, exact, 0, JPEG_BYTES.length);
		this.mvc.perform(upload(this.userA).file(jpegFile(exact))).andExpect(status().isOk());
		String existingKey = dbAvatarKey(this.userA);

		byte[] tooLarge = new byte[MAX_BYTES + 1];
		System.arraycopy(PNG_BYTES, 0, tooLarge, 0, PNG_BYTES.length);
		problem(upload(this.userA).file(pngFile(tooLarge)), 413, "PAYLOAD_TOO_LARGE");

		assertThat(dbAvatarKey(this.userA)).isEqualTo(existingKey);
		assertThat(this.objects).containsOnlyKeys(existingKey);
	}

	@Test
	void enforcesMediaTypeAndAuthentication() throws Exception {
		problem(post(AVATAR_PATH).header(AUTHORIZATION, bearer(this.userA))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{}"), 415, "UNSUPPORTED_MEDIA_TYPE");

		Instant now = Instant.now();
		String expired = this.jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
				JwtClaimsSet.builder()
					.subject(this.userA.getId().toString())
					.issuedAt(now.minus(Duration.ofDays(2)))
					.expiresAt(now.minus(Duration.ofDays(1)))
					.build()))
			.getTokenValue();

		for (String auth : new String[] { null, "Bearer khong-hop-le", "Bearer " + expired }) {
			MockMultipartHttpServletRequestBuilder postReq = multipart(AVATAR_PATH).file(jpegFile(JPEG_BYTES));
			var deleteReq = delete(AVATAR_PATH);
			if (auth != null) {
				postReq.header(AUTHORIZATION, auth);
				deleteReq.header(AUTHORIZATION, auth);
			}
			problem(postReq, 401, "UNAUTHORIZED");
			problem(deleteReq, 401, "UNAUTHORIZED");
		}

		String deletedUserToken = bearer(this.userA);
		this.users.deleteById(this.userA.getId());
		problem(multipart(AVATAR_PATH).header(AUTHORIZATION, deletedUserToken).file(jpegFile(JPEG_BYTES)), 401,
				"UNAUTHORIZED");
		problem(delete(AVATAR_PATH).header(AUTHORIZATION, deletedUserToken), 401, "UNAUTHORIZED");
		verifyNoInteractions(this.r2);
	}

	@Test
	void putFailureAndLostPutResponseKeepOldAvatarIntact() throws Exception {
		this.mvc.perform(upload(this.userA).file(jpegFile(JPEG_BYTES))).andExpect(status().isOk());
		String oldKey = dbAvatarKey(this.userA);

		doThrow(S3Exception.builder().statusCode(500).message("s3").build())
			.when(this.r2)
			.putObject(any(PutObjectRequest.class), any(RequestBody.class));
		problem(upload(this.userA).file(pngFile(PNG_BYTES)), 502, "EXTERNAL_SERVICE_ERROR");
		assertThat(dbAvatarKey(this.userA)).isEqualTo(oldKey);
		assertThat(this.objects).containsOnlyKeys(oldKey);

		doThrow(SdkClientException.create("sdk"))
			.when(this.r2)
			.putObject(any(PutObjectRequest.class), any(RequestBody.class));
		problem(upload(this.userA).file(pngFile(PNG_BYTES)), 503, "EXTERNAL_SERVICE_ERROR");
		assertThat(dbAvatarKey(this.userA)).isEqualTo(oldKey);
		assertThat(this.objects).containsOnlyKeys(oldKey);

		doAnswer(invocation -> {
			PutObjectRequest put = invocation.getArgument(0);
			this.objects.put(put.key(), new StoredObject(PNG_BYTES, "image/png"));
			throw SdkClientException.create("lost response");
		}).when(this.r2).putObject(any(PutObjectRequest.class), any(RequestBody.class));
		problem(upload(this.userA).file(pngFile(PNG_BYTES)), 503, "EXTERNAL_SERVICE_ERROR");
		assertThat(dbAvatarKey(this.userA)).isEqualTo(oldKey);
		assertThat(this.objects).containsOnlyKeys(oldKey);
	}

	@Test
	void commitFailureDeletesNewObjectAndKeepsOldAvatar() throws Exception {
		this.mvc.perform(upload(this.userA).file(jpegFile(JPEG_BYTES))).andExpect(status().isOk());
		String oldKey = dbAvatarKey(this.userA);

		this.jdbc.execute("""
				CREATE OR REPLACE FUNCTION test_fail_user_commit() RETURNS trigger AS $$
				BEGIN
				    RAISE EXCEPTION 'commit failure';
				END;
				$$ LANGUAGE plpgsql
				""");
		this.jdbc.execute("""
				CREATE CONSTRAINT TRIGGER test_user_commit_trigger
				    AFTER UPDATE ON users DEFERRABLE INITIALLY DEFERRED
				    FOR EACH ROW EXECUTE FUNCTION test_fail_user_commit()
				""");
		try {
			problem(upload(this.userA).file(pngFile(PNG_BYTES)), 500, "INTERNAL_ERROR");
			assertThat(dbAvatarKey(this.userA)).isEqualTo(oldKey);
			assertThat(this.objects).containsOnlyKeys(oldKey);
		}
		finally {
			this.jdbc.execute("DROP TRIGGER IF EXISTS test_user_commit_trigger ON users");
			this.jdbc.execute("DROP FUNCTION IF EXISTS test_fail_user_commit()");
		}
	}

	@Test
	void lostCommitResponseKeepsNewObjectWhenDbHasNewKeyOrWhenRereadFails() {
		// Chỉ lần commit đầu mất phản hồi; lần đọc lại sau đó thành công và phải thấy khóa mới đã được lưu.
		AtomicInteger commits = new AtomicInteger();
		PlatformTransactionManager throwAfterCommit = new PlatformTransactionManager() {
			@Override
			public TransactionStatus getTransaction(TransactionDefinition definition) {
				return AvatarControllerTests.this.transactionManager.getTransaction(definition);
			}

			@Override
			public void commit(TransactionStatus status) {
				AvatarControllerTests.this.transactionManager.commit(status);
				if (commits.incrementAndGet() == 1) {
					throw new RuntimeException("lost commit response");
				}
			}

			@Override
			public void rollback(TransactionStatus status) {
				AvatarControllerTests.this.transactionManager.rollback(status);
			}
		};
		AvatarService service1 = new AvatarService(this.users, this.userService, this.storage, throwAfterCommit);
		assertThatThrownBy(() -> service1.change(this.userA.getId(), parts(jpegFile(JPEG_BYTES))))
			.hasMessage("lost commit response");
		String key1 = dbAvatarKey(this.userA);
		assertThat(commits).hasValue(2);
		assertThat(key1).startsWith("avatars/");
		assertThat(this.objects).containsOnlyKeys(key1);

		AtomicInteger txCount = new AtomicInteger();
		PlatformTransactionManager failReread = new PlatformTransactionManager() {
			@Override
			public TransactionStatus getTransaction(TransactionDefinition definition) {
				if (txCount.incrementAndGet() > 1) {
					throw new RuntimeException("reread connection lost");
				}
				return AvatarControllerTests.this.transactionManager.getTransaction(definition);
			}

			@Override
			public void commit(TransactionStatus status) {
				AvatarControllerTests.this.transactionManager.commit(status);
				throw new RuntimeException("lost commit response 2");
			}

			@Override
			public void rollback(TransactionStatus status) {
				AvatarControllerTests.this.transactionManager.rollback(status);
			}
		};
		AvatarService service2 = new AvatarService(this.users, this.userService, this.storage, failReread);
		assertThatThrownBy(() -> service2.change(this.userA.getId(), parts(pngFile(PNG_BYTES))))
			.hasMessage("lost commit response 2");
		String key2 = dbAvatarKey(this.userA);
		assertThat(key2).isNotEqualTo(key1);
		assertThat(this.objects).containsKey(key2);
	}

	@Test
	void changingAndRemovingAvatarDoesNotAffectOtherUsers() throws Exception {
		this.mvc.perform(upload(this.userA).file(jpegFile(JPEG_BYTES))).andExpect(status().isOk());
		this.mvc.perform(upload(this.userB).file(pngFile(PNG_BYTES))).andExpect(status().isOk());
		String keyB = dbAvatarKey(this.userB);

		this.mvc.perform(upload(this.userA).file(pngFile(PNG_BYTES))).andExpect(status().isOk());
		this.mvc.perform(delete(AVATAR_PATH).header(AUTHORIZATION, bearer(this.userA))).andExpect(status().isOk());

		assertThat(dbAvatarKey(this.userB)).isEqualTo(keyB);
		assertThat(this.objects).containsOnlyKeys(keyB);
		StoredObject storedB = this.objects.get(keyB);
		assertThat(storedB.bytes()).isEqualTo(PNG_BYTES);
		assertThat(storedB.contentType()).isEqualTo("image/png");
	}

	@Test
	void concurrentChangesForSameUserLeaveOnlyDbKeyObject() throws Exception {
		CyclicBarrier barrier = new CyclicBarrier(2);
		when(this.r2.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenAnswer(invocation -> {
			PutObjectRequest put = invocation.getArgument(0);
			RequestBody body = invocation.getArgument(1);
			try (var input = body.contentStreamProvider().newStream()) {
				this.objects.put(put.key(), new StoredObject(input.readAllBytes(), put.contentType()));
			}
			barrier.await(10, TimeUnit.SECONDS);
			return PutObjectResponse.builder().build();
		});

		Future<Integer> first = this.executor.submit(() -> this.mvc
			.perform(upload(this.userA).file(jpegFile(JPEG_BYTES)))
			.andReturn()
			.getResponse()
			.getStatus());
		Future<Integer> second = this.executor.submit(() -> this.mvc
			.perform(upload(this.userA).file(pngFile(PNG_BYTES)))
			.andReturn()
			.getResponse()
			.getStatus());

		assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(200);
		assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(200);

		String dbKey = dbAvatarKey(this.userA);
		assertThat(this.objects).containsOnlyKeys(dbKey);
	}

	@Test
	void concurrentPatchWaitsForHeldAvatarUpdateAndKeepsBothChanges() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		String newKey = "avatars/held-key";
		this.objects.put(newKey, new StoredObject(JPEG_BYTES, "image/jpeg"));

		Future<?> heldAvatar = runInHeldTransaction(() -> {
			User user = this.users.findByIdForUpdate(this.userA.getId()).orElseThrow();
			user.changeAvatarKey(newKey);
			this.users.saveAndFlush(user);
		}, release);

		Future<UserResponse> patchFuture = this.executor
			.submit(() -> this.userService.updateCurrentUser(this.userA.getId(), new UpdateUserRequest("Tên mới")));
		assertThatThrownBy(() -> patchFuture.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

		release.countDown();
		heldAvatar.get(10, TimeUnit.SECONDS);
		UserResponse response = patchFuture.get(10, TimeUnit.SECONDS);
		assertThat(response.fullName()).isEqualTo("Tên mới");
		assertSignedUrlMatchesKey(response.avatarUrl(), newKey);
		assertThat(dbAvatarKey(this.userA)).isEqualTo(newKey);
		assertThat(this.users.findById(this.userA.getId()).orElseThrow().getFullName()).isEqualTo("Tên mới");
	}

	@Test
	void concurrentAvatarChangeWaitsForHeldPatchAndKeepsBothChanges() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		Future<?> heldPatch = runInHeldTransaction(
				() -> this.userService.updateCurrentUser(this.userA.getId(), new UpdateUserRequest("Tên mới")),
				release);

		Future<UserResponse> avatarFuture = this.executor
			.submit(() -> this.avatarService.change(this.userA.getId(), parts(pngFile(PNG_BYTES))));
		assertThatThrownBy(() -> avatarFuture.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

		release.countDown();
		heldPatch.get(10, TimeUnit.SECONDS);
		UserResponse response = avatarFuture.get(10, TimeUnit.SECONDS);
		String dbKey = dbAvatarKey(this.userA);
		assertThat(response.fullName()).isEqualTo("Tên mới");
		assertSignedUrlMatchesKey(response.avatarUrl(), dbKey);
		assertThat(this.users.findById(this.userA.getId()).orElseThrow().getFullName()).isEqualTo("Tên mới");
	}

	private Future<?> runInHeldTransaction(Runnable action, CountDownLatch release) throws InterruptedException {
		CountDownLatch actionDone = new CountDownLatch(1);
		TransactionTemplate transaction = new TransactionTemplate(this.transactionManager);
		Future<?> future = this.executor.submit(() -> transaction.executeWithoutResult(status -> {
			action.run();
			actionDone.countDown();
			try {
				release.await(10, TimeUnit.SECONDS);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		}));
		assertThat(actionDone.await(10, TimeUnit.SECONDS)).isTrue();
		return future;
	}

	private MockMultipartHttpServletRequestBuilder upload(User user) {
		return multipart(AVATAR_PATH).header(AUTHORIZATION, bearer(user));
	}

	private String bearer(User user) {
		return "Bearer " + this.tokens.issueAccessToken(user).getTokenValue();
	}

	private String dbAvatarKey(User user) {
		return this.jdbc.queryForObject("SELECT avatar_key FROM users WHERE id = ?", String.class, user.getId());
	}

	private ResultActions problem(RequestBuilder request, int status, String code) throws Exception {
		return this.mvc.perform(request)
			.andExpect(status().is(status))
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value(code));
	}

	private static void assertSignedUrlMatchesKey(String url, String key) {
		URI uri = URI.create(url);
		assertThat(uri.getPath()).endsWith("/" + key);
		assertThat(uri.getQuery()).contains("X-Amz-Expires=3600").contains("X-Amz-Signature=");
	}

	private static MockMultipartFile jpegFile(byte[] bytes) {
		return new MockMultipartFile("file", "avatar.jpg", "image/jpeg", bytes);
	}

	private static MockMultipartFile pngFile(byte[] bytes) {
		return new MockMultipartFile("file", "avatar.png", "image/png", bytes);
	}

	private static MultiValueMap<String, MultipartFile> parts(MultipartFile file) {
		MultiValueMap<String, MultipartFile> map = new LinkedMultiValueMap<>();
		map.add("file", file);
		return map;
	}

	private record StoredObject(byte[] bytes, String contentType) {
	}

}
