package com.teamwork.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.config.JwtProperties;
import com.teamwork.backend.config.MailConfig;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Đổi mật khẩu, quên mật khẩu và đặt lại mật khẩu (#36) với CSDL và Spring Security thật; chỉ {@link JavaMailSender} là
 * bản giả.
 */
@SpringBootTest(properties = { "app.notifications.deadline-scan-delay=PT24H", "app.mail.host=smtp.test.invalid",
		"app.mail.username=tai-khoan-smtp", "app.mail.password=mat-khau-smtp",
		"app.mail.frontend-url=https://teamsync.example.test" })
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, PasswordTests.ClockConfig.class })
@ExtendWith(OutputCaptureExtension.class)
class PasswordTests {

	private static final String CHANGE_PATH = "/api/users/me/password";

	private static final String FORGOT_PATH = "/api/auth/forgot-password";

	private static final String RESET_PATH = "/api/auth/reset-password";

	private static final String EMAIL = "a@example.com";

	private static final String OLD_PASSWORD = "mat-khau-cu-123";

	private static final String NEW_PASSWORD = "mat-khau-moi-456";

	private static final String INVALID_RESET_TOKEN_MESSAGE = "Liên kết đặt lại mật khẩu không hợp lệ hoặc đã hết hạn";

	private static final Pattern RESET_LINK = Pattern
		.compile("https://teamsync\\.example\\.test/reset-password\\?token=([\\w.-]+)");

	@MockitoBean
	private JavaMailSender mailSender;

	@Autowired
	@Qualifier(MailConfig.MAIL_TASK_EXECUTOR)
	private ThreadPoolTaskExecutor mailExecutor;

	@Autowired
	private MockMvc mvc;

	@Autowired
	private UserRepository users;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private JwtTokenService accessTokens;

	@Autowired
	private PasswordResetTokenService resetTokens;

	@Autowired
	private MutableClock clock;

	@Autowired
	private Environment environment;

	private User user;

	@BeforeEach
	void createAccount() {
		this.users.deleteAll();
		this.user = this.users.save(new User("Nguyễn Văn A", EMAIL, this.passwordEncoder.encode(OLD_PASSWORD)));
	}

	@AfterEach
	void cleanUp() {
		awaitMailQueue();
		this.users.deleteAll();
	}

	/**
	 * Devtools tự bật mục này và in mật khẩu bị từ chối ra log. Devtools không chạy trong test nên kiểm tra thẳng cấu hình:
	 * phải tắt tường minh thì mới thắng giá trị mặc định của devtools.
	 */
	@Test
	void rejectedValuesAreNotLoggedEvenWithDevtools() {
		assertThat(this.environment.getProperty("spring.mvc.log-resolved-exception")).isEqualTo("false");
	}

	// Đổi mật khẩu

	@Test
	void changedPasswordReplacesOldOneAndKeepsSession() throws Exception {
		String accessToken = accessToken();

		change(accessToken, changeJson(OLD_PASSWORD, NEW_PASSWORD, NEW_PASSWORD)).andExpect(status().isNoContent())
			.andExpect(content().string(""));

		assertOnlyNewPasswordLogsIn();
		assertThat(storedHash()).startsWith("$2").doesNotContain(NEW_PASSWORD);
		this.mvc.perform(get("/api/users/me").header(AUTHORIZATION, "Bearer " + accessToken))
			.andExpect(status().isOk());
	}

	@Test
	void wrongCurrentPasswordReturns400Not401() throws Exception {
		change(accessToken(), changeJson("khong-dung-dau", NEW_PASSWORD, NEW_PASSWORD))
			.andExpect(fieldError("currentPassword", "Mật khẩu hiện tại không đúng"));

		assertPasswordUnchanged();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"currentPassword\":\"\",", "{" })
	void missingCurrentPasswordReturns400(String start) throws Exception {
		change(accessToken(), start + newPasswordFields(NEW_PASSWORD, NEW_PASSWORD) + "}")
			.andExpect(fieldError("currentPassword", "Mật khẩu hiện tại không được để trống"));
	}

	/** BCrypt chỉ so 72 byte đầu: mật khẩu đúng dài 72 byte cộng ký tự thừa vẫn phải bị coi là sai. */
	@Test
	void currentPasswordBeyondBcryptLimitIsWrong() throws Exception {
		String longest = "ệ".repeat(24);
		this.user.changePasswordHash(this.passwordEncoder.encode(longest));
		this.users.save(this.user);

		change(accessToken(), changeJson(longest + "x", NEW_PASSWORD, NEW_PASSWORD))
			.andExpect(fieldError("currentPassword", "Mật khẩu hiện tại không đúng"));
		change(accessToken(), changeJson(longest, NEW_PASSWORD, NEW_PASSWORD)).andExpect(status().isNoContent());
	}

	@Test
	void invalidNewPasswordIsRejectedWhenChanging() throws Exception {
		for (String invalid : invalidPasswords()) {
			change(accessToken(), changeJson(OLD_PASSWORD, invalid, invalid)).andExpect(fieldErrorOn("newPassword"));
		}
		change(accessToken(), "{\"currentPassword\":\"" + OLD_PASSWORD + "\",\"confirmPassword\":\"x\"}")
			.andExpect(fieldErrorOn("newPassword"));
		change(accessToken(), changeJson(OLD_PASSWORD, NEW_PASSWORD, NEW_PASSWORD + "x"))
			.andExpect(fieldError("confirmPassword", "Mật khẩu xác nhận không khớp"));
		change(accessToken(), changeJson(OLD_PASSWORD, OLD_PASSWORD, OLD_PASSWORD))
			.andExpect(fieldError("newPassword", "Mật khẩu mới phải khác mật khẩu hiện tại"));

		assertPasswordUnchanged();
	}

	@Test
	void changingPasswordRequiresLogin() throws Exception {
		this.mvc.perform(json(put(CHANGE_PATH), changeJson(OLD_PASSWORD, NEW_PASSWORD, NEW_PASSWORD)))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		assertPasswordUnchanged();
	}

	@Test
	void changingPasswordOfDeletedAccountReturns401() throws Exception {
		String accessToken = accessToken();
		this.users.deleteAll();

		change(accessToken, changeJson(OLD_PASSWORD, NEW_PASSWORD, NEW_PASSWORD)).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	// Quên mật khẩu

	@Test
	void forgotPasswordSendsOneEmailWithWorkingLink() throws Exception {
		forgot("  A@Example.COM ").andExpect(status().isNoContent()).andExpect(content().string(""));

		assertThat(sentEmails()).singleElement().satisfies((email) -> {
			assertThat(email.getTo()).containsExactly(EMAIL);
			assertThat(email.getText()).contains("30 phút").containsPattern(RESET_LINK);
		});
		reset(tokenInEmail(), NEW_PASSWORD).andExpect(status().isNoContent());
		assertOnlyNewPasswordLogsIn();
	}

	@Test
	void forgotPasswordForUnknownEmailLooksTheSameButSendsNothing() throws Exception {
		forgot("khong-co@example.com").andExpect(status().isNoContent()).andExpect(content().string(""));

		assertThat(sentEmails()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "khong-phai-email" })
	void forgotPasswordRejectsMalformedEmail(String email) throws Exception {
		forgot(email).andExpect(fieldErrorOn("email"));

		assertThat(sentEmails()).isEmpty();
	}

	@Test
	void secondRequestWithinSixtySecondsSendsNothing() throws Exception {
		forgot(EMAIL).andExpect(status().isNoContent());
		this.clock.advance(Duration.ofSeconds(59));
		forgot("A@example.com").andExpect(status().isNoContent());
		assertThat(sentEmails()).hasSize(1);

		this.clock.advance(Duration.ofSeconds(1));
		forgot(EMAIL).andExpect(status().isNoContent());
		assertThat(sentEmails()).hasSize(2);
	}

	/** Giới hạn tính riêng từng tài khoản. */
	@Test
	void throttleDoesNotAffectOtherAccounts() throws Exception {
		this.users.save(new User("Trần Thị B", "b@example.com", this.passwordEncoder.encode(OLD_PASSWORD)));

		forgot(EMAIL).andExpect(status().isNoContent());
		forgot("b@example.com").andExpect(status().isNoContent());

		assertThat(sentEmails()).hasSize(2);
	}

	@Test
	void failedEmailStillReturns204AndLogsNoSecret(CapturedOutput output) throws Exception {
		doThrow(new MailSendException("SMTP hỏng")).when(this.mailSender).send(any(SimpleMailMessage.class));

		forgot(EMAIL).andExpect(status().isNoContent());

		String token = tokenInEmail();
		assertThat(output).contains("WARN").contains("Không gửi được email PASSWORD_RESET").doesNotContain(token);
	}

	// Đặt lại mật khẩu

	@Test
	void tokenWorksOnlyOnce(CapturedOutput output) throws Exception {
		String token = this.resetTokens.issue(this.user);

		reset(token, NEW_PASSWORD).andExpect(status().isNoContent()).andExpect(content().string(""));
		assertInvalidToken(reset(token, "mat-khau-khac-789"));

		assertOnlyNewPasswordLogsIn();
		assertThat(output).doesNotContain(token).doesNotContain(NEW_PASSWORD).doesNotContain("reset-password?token");
	}

	/** Đổi mật khẩu khi đang đăng nhập cũng làm liên kết đã gửi trước đó mất hiệu lực. */
	@Test
	void tokenIsInvalidAfterPasswordChangedAnotherWay() throws Exception {
		String token = this.resetTokens.issue(this.user);
		change(accessToken(), changeJson(OLD_PASSWORD, NEW_PASSWORD, NEW_PASSWORD)).andExpect(status().isNoContent());

		assertInvalidToken(reset(token, "mat-khau-khac-789"));
		assertOnlyNewPasswordLogsIn();
	}

	@Test
	void concurrentResetsWithSameTokenSucceedOnce() throws Exception {
		String token = this.resetTokens.issue(this.user);
		CyclicBarrier start = new CyclicBarrier(2);
		List<Callable<Integer>> requests = new ArrayList<>();
		for (String password : List.of("mat-khau-luong-1", "mat-khau-luong-2")) {
			requests.add(() -> {
				start.await(20, TimeUnit.SECONDS);
				return reset(token, password).andReturn().getResponse().getStatus();
			});
		}
		List<Integer> statuses = new ArrayList<>();
		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			for (Future<Integer> result : executor.invokeAll(requests)) {
				statuses.add(result.get());
			}
		}

		assertThat(statuses).containsExactlyInAnyOrder(204, 400);
	}

	@Test
	void tokenExpiresAfterThirtyMinutes() throws Exception {
		String token = this.resetTokens.issue(this.user);
		this.clock.advance(Duration.ofMinutes(30).plusSeconds(1));
		assertInvalidToken(reset(token, NEW_PASSWORD));
		assertPasswordUnchanged();

		this.clock.advance(Duration.ofSeconds(-2));
		reset(token, NEW_PASSWORD).andExpect(status().isNoContent());
	}

	@Test
	void missingMalformedOrForgedTokenIsRejected() throws Exception {
		String forged = new PasswordResetTokenService(new JwtProperties("khoa-ky-khac-dai-it-nhat-32-byte-cho-test"),
				this.clock)
			.issue(this.user);

		assertInvalidToken(reset(forged, NEW_PASSWORD));
		assertInvalidToken(reset("khong-phai-jwt", NEW_PASSWORD));
		assertInvalidToken(reset("", NEW_PASSWORD));
		assertInvalidToken(this.mvc
			.perform(json(post(RESET_PATH), "{" + newPasswordFields(NEW_PASSWORD, NEW_PASSWORD) + "}")));
		assertPasswordUnchanged();
	}

	@Test
	void tokenOfDeletedAccountIsRejected() throws Exception {
		String token = this.resetTokens.issue(this.user);
		this.users.deleteAll();

		assertInvalidToken(reset(token, NEW_PASSWORD));
	}

	/** Lỗi ở ô mật khẩu không làm mất token: sửa rồi gửi lại được. */
	@Test
	void invalidNewPasswordIsRejectedWhenResettingButTokenStaysUsable() throws Exception {
		String token = this.resetTokens.issue(this.user);
		for (String invalid : invalidPasswords()) {
			reset(token, invalid).andExpect(fieldErrorOn("newPassword"));
		}
		this.mvc.perform(json(post(RESET_PATH), resetJson(token, NEW_PASSWORD, "khac-hoan-toan")))
			.andExpect(fieldError("confirmPassword", "Mật khẩu xác nhận không khớp"));
		reset(token, OLD_PASSWORD)
			.andExpect(fieldError("newPassword", "Mật khẩu mới phải khác mật khẩu hiện tại"));
		assertPasswordUnchanged();

		reset(token, NEW_PASSWORD).andExpect(status().isNoContent());
	}

	@Test
	void accessTokenAndResetTokenAreNotInterchangeable() throws Exception {
		this.mvc
			.perform(get("/api/users/me").header(AUTHORIZATION, "Bearer " + this.resetTokens.issue(this.user)))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		assertInvalidToken(reset(accessToken(), NEW_PASSWORD));
	}

	// Lỗi chung

	@ParameterizedTest
	@CsvSource({ "PUT," + CHANGE_PATH, "POST," + FORGOT_PATH, "POST," + RESET_PATH })
	void brokenJsonReturns400AndMissingContentTypeReturns415(String method, String path) throws Exception {
		String bearer = "Bearer " + accessToken();
		this.mvc.perform(json(request(method, path), "{\"email\":").header(AUTHORIZATION, bearer))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		this.mvc.perform(request(method, path).content("{}").header(AUTHORIZATION, bearer))
			.andExpect(status().isUnsupportedMediaType())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
	}

	/** Mỗi lần chỉ một trường sai kiểu, các trường còn lại hợp lệ. */
	@ParameterizedTest
	@ValueSource(strings = { "98765432", "true", "{\"a\":\"b\"}", "[\"98765432\"]" })
	void nonStringFieldReturns400BadRequestAndKeepsPassword(String value) throws Exception {
		String accessToken = accessToken();
		String validChange = changeJson(OLD_PASSWORD, "98765432", "98765432");
		for (String field : List.of("currentPassword", "newPassword", "confirmPassword")) {
			assertBadRequest(change(accessToken, withRawValue(validChange, field, value)));
		}
		String validReset = resetJson(this.resetTokens.issue(this.user), "98765432", "98765432");
		for (String field : List.of("token", "newPassword", "confirmPassword")) {
			assertBadRequest(this.mvc.perform(json(post(RESET_PATH), withRawValue(validReset, field, value))));
		}
		assertBadRequest(this.mvc.perform(json(post(FORGOT_PATH), "{\"email\":" + value + "}")));

		assertPasswordUnchanged();
		assertThat(sentEmails()).isEmpty();
	}

	@Test
	void nullFieldsKeepTheirOwnErrors() throws Exception {
		change(accessToken(), withRawValue(changeJson(OLD_PASSWORD, NEW_PASSWORD, NEW_PASSWORD), "currentPassword", "null"))
			.andExpect(fieldError("currentPassword", "Mật khẩu hiện tại không được để trống"));
		this.mvc.perform(json(post(FORGOT_PATH), "{\"email\":null}"))
			.andExpect(fieldError("email", "Email không được để trống"));
		assertInvalidToken(this.mvc.perform(
				json(post(RESET_PATH), withRawValue(resetJson("x", NEW_PASSWORD, NEW_PASSWORD), "token", "null"))));
	}

	/** Thay giá trị chuỗi của một trường bằng một giá trị JSON viết nguyên văn. */
	private static String withRawValue(String body, String field, String value) {
		String changed = body.replaceFirst("\"" + field + "\":\"[^\"]*\"",
				Matcher.quoteReplacement("\"" + field + "\":" + value));
		assertThat(changed).isNotEqualTo(body);
		return changed;
	}

	private static void assertBadRequest(ResultActions result) throws Exception {
		result.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	/** Quá ngắn, quá 64 ký tự, và 25 ký tự nhưng 75 byte UTF-8. */
	private static List<String> invalidPasswords() {
		return List.of("ngan-7k", "x".repeat(65), "ệ".repeat(25));
	}

	private static MockHttpServletRequestBuilder request(String method, String path) {
		return method.equals("PUT") ? put(path) : post(path);
	}

	private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
		return request.contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private static String newPasswordFields(String newPassword, String confirmPassword) {
		return "\"newPassword\":\"" + newPassword + "\",\"confirmPassword\":\"" + confirmPassword + "\"";
	}

	private static String changeJson(String currentPassword, String newPassword, String confirmPassword) {
		return "{\"currentPassword\":\"" + currentPassword + "\"," + newPasswordFields(newPassword, confirmPassword)
				+ "}";
	}

	private static String resetJson(String token, String newPassword, String confirmPassword) {
		return "{\"token\":\"" + token + "\"," + newPasswordFields(newPassword, confirmPassword) + "}";
	}

	private String accessToken() {
		return this.accessTokens.issueAccessToken(this.user).getTokenValue();
	}

	private ResultActions change(String accessToken, String body) throws Exception {
		return this.mvc.perform(json(put(CHANGE_PATH), body).header(AUTHORIZATION, "Bearer " + accessToken));
	}

	private ResultActions forgot(String email) throws Exception {
		return this.mvc.perform(json(post(FORGOT_PATH), "{\"email\":\"" + email + "\"}"));
	}

	private ResultActions reset(String token, String newPassword) throws Exception {
		return this.mvc.perform(json(post(RESET_PATH), resetJson(token, newPassword, newPassword)));
	}

	private ResultActions login(String password) throws Exception {
		return this.mvc.perform(json(post("/api/auth/login"),
				"{\"email\":\"" + EMAIL + "\",\"password\":\"" + password + "\"}"));
	}

	private static ResultMatcher fieldErrorOn(String field) {
		return (result) -> {
			status().isBadRequest().match(result);
			content().contentType(MediaType.APPLICATION_PROBLEM_JSON).match(result);
			jsonPath("$.code").value("VALIDATION_ERROR").match(result);
			jsonPath("$.errors[*].field", hasItem(field)).match(result);
		};
	}

	private static ResultMatcher fieldError(String field, String message) {
		return (result) -> {
			fieldErrorOn(field).match(result);
			jsonPath("$.errors[*].field", contains(field)).match(result);
			jsonPath("$.errors[0].message").value(message).match(result);
		};
	}

	private static void assertInvalidToken(ResultActions result) throws Exception {
		result.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("INVALID_RESET_TOKEN"))
			.andExpect(jsonPath("$.detail").value(INVALID_RESET_TOKEN_MESSAGE))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	private void assertOnlyNewPasswordLogsIn() throws Exception {
		login(NEW_PASSWORD).andExpect(status().isOk());
		login(OLD_PASSWORD).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
	}

	private void assertPasswordUnchanged() {
		assertThat(storedHash()).isEqualTo(this.user.getPasswordHash());
	}

	private String storedHash() {
		return this.users.findById(this.user.getId()).orElseThrow().getPasswordHash();
	}

	private String tokenInEmail() {
		Matcher link = RESET_LINK.matcher(sentEmails().getFirst().getText());
		assertThat(link.find()).isTrue();
		return link.group(1);
	}

	private List<SimpleMailMessage> sentEmails() {
		awaitMailQueue();
		return mockingDetails(this.mailSender).getInvocations()
			.stream()
			.map((invocation) -> (SimpleMailMessage) invocation.getArgument(0))
			.toList();
	}

	/** Hàng đợi theo thứ tự: mọi luồng gửi cùng tới được rào chắn thì các email xếp trước đó đã xử lý xong. */
	private void awaitMailQueue() {
		int threads = this.mailExecutor.getCorePoolSize();
		CyclicBarrier barrier = new CyclicBarrier(threads + 1);
		for (int i = 0; i < threads; i++) {
			this.mailExecutor.execute(() -> await(barrier));
		}
		await(barrier);
	}

	private static void await(CyclicBarrier barrier) {
		try {
			barrier.await(20, TimeUnit.SECONDS);
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class ClockConfig {

		@Bean
		@Primary
		MutableClock testClock() {
			return new MutableClock(Instant.now().truncatedTo(ChronoUnit.SECONDS));
		}

	}

	static class MutableClock extends Clock {

		private volatile Instant now;

		MutableClock(Instant now) {
			this.now = now;
		}

		void advance(Duration duration) {
			this.now = this.now.plus(duration);
		}

		@Override
		public Instant instant() {
			return this.now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneId.of("Asia/Ho_Chi_Minh");
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return Clock.fixed(this.now, zone);
		}

	}

}
