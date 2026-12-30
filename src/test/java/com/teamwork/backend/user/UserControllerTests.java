package com.teamwork.backend.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.stream.Stream;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.common.error.CommonErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Xem và cập nhật thông tin người đang đăng nhập ({@code GET} và {@code PATCH /api/users/me}) với cơ sở dữ liệu
 * thật và cấu hình Spring Security thật của ứng dụng.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UserControllerTests {

	private static final String ME_PATH = "/api/users/me";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private JwtTokenService jwtTokenService;

	@Autowired
	private JwtEncoder jwtEncoder;

	private User userA;

	private User userB;

	@BeforeEach
	void createAccounts() {
		this.userRepository.deleteAll();
		this.userA = this.userRepository.save(new User("Nguyễn Văn A", "a@example.com", "$2a$10$hashA"));
		this.userB = this.userRepository.save(new User("Trần Thị B", "b@example.com", "$2a$10$hashB"));
	}

	/** Người gọi được xác định từ token, nên mỗi token chỉ thấy đúng tài khoản của mình. */
	@Test
	void meReturnsAccountOfTokenOwner() throws Exception {
		this.mockMvc.perform(get(ME_PATH).header(AUTHORIZATION, bearerTokenOf(this.userB)))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			// Đúng 5 trường của hợp đồng; không có mật khẩu hay mã băm
			.andExpect(jsonPath("$.*", hasSize(5)))
			.andExpect(jsonPath("$.id").value(this.userB.getId()))
			.andExpect(jsonPath("$.fullName").value("Trần Thị B"))
			.andExpect(jsonPath("$.email").value("b@example.com"))
			.andExpect(jsonPath("$.createdAt").value(this.userB.getCreatedAt().toString()))
			.andExpect(jsonPath("$.avatarUrl").value(nullValue()));
	}

	@Test
	void meWithoutTokenReturns401() throws Exception {
		this.mockMvc.perform(get(ME_PATH))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	@Test
	void meWithExpiredTokenReturns401() throws Exception {
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.subject(this.userA.getId().toString())
			.issuedAt(now.minus(Duration.ofDays(2)))
			.expiresAt(now.minus(Duration.ofDays(1)))
			.build();
		String expiredToken = this.jwtEncoder
			.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
			.getTokenValue();

		this.mockMvc.perform(get(ME_PATH).header(AUTHORIZATION, "Bearer " + expiredToken))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	/** Token còn hạn nhưng tài khoản không còn: frontend nhận 401 và đưa người dùng về trang Đăng nhập. */
	@Test
	void tokenOfDeletedAccountReturns401() throws Exception {
		String token = bearerTokenOf(this.userA);
		this.userRepository.delete(this.userA);

		this.mockMvc.perform(get(ME_PATH).header(AUTHORIZATION, token))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
			.andExpect(jsonPath("$.instance").value(ME_PATH));
	}

	/**
	 * Sửa họ tên xong không cần đăng nhập lại: cùng token đó gọi {@code GET /api/users/me} thấy ngay họ tên mới.
	 */
	@Test
	void updateFullNameReturnsUpdatedAccountAndSameTokenSeesNewName() throws Exception {
		String token = bearerTokenOf(this.userA);

		this.mockMvc.perform(patchMe(token, """
				{"fullName": "Nguyễn Văn An"}
				"""))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			// Cùng dạng response với GET /api/users/me
			.andExpect(jsonPath("$.*", hasSize(5)))
			.andExpect(jsonPath("$.id").value(this.userA.getId()))
			.andExpect(jsonPath("$.fullName").value("Nguyễn Văn An"))
			.andExpect(jsonPath("$.email").value("a@example.com"))
			.andExpect(jsonPath("$.createdAt").value(this.userA.getCreatedAt().toString()))
			.andExpect(jsonPath("$.avatarUrl").value(nullValue()));

		this.mockMvc.perform(get(ME_PATH).header(AUTHORIZATION, token))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.fullName").value("Nguyễn Văn An"));
		assertThat(reload(this.userA).getFullName()).isEqualTo("Nguyễn Văn An");
	}

	@Test
	void updateFullNameStripsSurroundingWhitespace() throws Exception {
		this.mockMvc.perform(patchMe(bearerTokenOf(this.userA), """
				{"fullName": "  Lê Văn C \\t "}
				"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.fullName").value("Lê Văn C"));

		assertThat(reload(this.userA).getFullName()).isEqualTo("Lê Văn C");
	}

	@Test
	void updateFullNameAcceptsExactly100Characters() throws Exception {
		String fullName = "a".repeat(100);

		this.mockMvc.perform(patchMe(bearerTokenOf(this.userA), "{\"fullName\": \"" + fullName + "\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.fullName").value(fullName));
	}

	@ParameterizedTest
	@MethodSource("invalidFullNames")
	void updateInvalidFullNameReturns400WithFieldError(String body, String message) throws Exception {
		this.mockMvc.perform(patchMe(bearerTokenOf(this.userA), body))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage()))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("fullName"))
			.andExpect(jsonPath("$.errors[0].message").value(message));

		assertThat(reload(this.userA).getFullName()).isEqualTo("Nguyễn Văn A");
	}

	static Stream<Arguments> invalidFullNames() {
		return Stream.of(Arguments.of("{\"fullName\": \"\"}", "Họ tên không được để trống"),
				Arguments.of("{\"fullName\": \"   \"}", "Họ tên không được để trống"),
				Arguments.of("{\"fullName\": null}", "Họ tên không được để trống"),
				Arguments.of("{}", "Họ tên không được để trống"),
				Arguments.of("{\"fullName\": \"" + "a".repeat(101) + "\"}", "Họ tên tối đa 100 ký tự"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "123", "true", "{\"a\": \"b\"}", "[\"Tên mới\"]" })
	void updateNonStringFullNameReturns400BadRequestAndKeepsOldName(String value) throws Exception {
		this.mockMvc.perform(patchMe(bearerTokenOf(this.userA), "{\"fullName\": " + value + "}"))
			.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage()))
			.andExpect(jsonPath("$.errors").doesNotExist());

		assertThat(reload(this.userA).getFullName()).isEqualTo("Nguyễn Văn A");
	}

	/**
	 * Email, mật khẩu và id gửi kèm bị bỏ qua: chỉ họ tên của chính người gọi (theo token) được đổi, không đụng tới
	 * tài khoản có id được gửi lên.
	 */
	@Test
	void updateIgnoresEmailPasswordAndIdInBody() throws Exception {
		String body = """
				{
				  "fullName": "Tên mới",
				  "email": "khac@example.com",
				  "password": "matkhaumoi123",
				  "id": %d
				}
				""".formatted(this.userB.getId());

		this.mockMvc.perform(patchMe(bearerTokenOf(this.userA), body))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(this.userA.getId()))
			.andExpect(jsonPath("$.fullName").value("Tên mới"))
			.andExpect(jsonPath("$.email").value("a@example.com"));

		User reloadedA = reload(this.userA);
		assertThat(reloadedA.getFullName()).isEqualTo("Tên mới");
		assertThat(reloadedA.getEmail()).isEqualTo("a@example.com");
		assertThat(reloadedA.getPasswordHash()).isEqualTo("$2a$10$hashA");
		User reloadedB = reload(this.userB);
		assertThat(reloadedB.getFullName()).isEqualTo("Trần Thị B");
		assertThat(reloadedB.getEmail()).isEqualTo("b@example.com");
	}

	@Test
	void updateWithoutTokenReturns401() throws Exception {
		this.mockMvc
			.perform(patch(ME_PATH).contentType(MediaType.APPLICATION_JSON).content("{\"fullName\": \"Tên mới\"}"))
			.andExpectAll(problem(401, "UNAUTHORIZED", CommonErrorCode.UNAUTHORIZED.defaultMessage()))
			.andExpect(jsonPath("$.errors").doesNotExist());

		assertThat(reload(this.userA).getFullName()).isEqualTo("Nguyễn Văn A");
	}

	@Test
	void updateWithTokenOfDeletedAccountReturns401() throws Exception {
		String token = bearerTokenOf(this.userA);
		this.userRepository.delete(this.userA);

		this.mockMvc.perform(patchMe(token, "{\"fullName\": \"Tên mới\"}"))
			.andExpectAll(problem(401, "UNAUTHORIZED", CommonErrorCode.UNAUTHORIZED.defaultMessage()));
	}

	@Test
	void updateWithMalformedJsonReturns400BadRequest() throws Exception {
		this.mockMvc.perform(patchMe(bearerTokenOf(this.userA), "{\"fullName\": "))
			.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage()))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void updateWithoutJsonContentTypeReturns415() throws Exception {
		this.mockMvc
			.perform(patch(ME_PATH).header(AUTHORIZATION, bearerTokenOf(this.userA))
				.content("{\"fullName\": \"Tên mới\"}"))
			.andExpectAll(problem(415, "UNSUPPORTED_MEDIA_TYPE",
					CommonErrorCode.UNSUPPORTED_MEDIA_TYPE.defaultMessage()));

		assertThat(reload(this.userA).getFullName()).isEqualTo("Nguyễn Văn A");
	}

	private static MockHttpServletRequestBuilder patchMe(String bearerToken, String body) {
		return patch(ME_PATH).header(AUTHORIZATION, bearerToken).contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private static ResultMatcher[] problem(int status, String code, String detail) {
		return new ResultMatcher[] { status().is(status), content().contentType(MediaType.APPLICATION_PROBLEM_JSON),
				jsonPath("$.status").value(status), jsonPath("$.code").value(code), jsonPath("$.detail").value(detail),
				jsonPath("$.instance").value(ME_PATH) };
	}

	private User reload(User user) {
		return this.userRepository.findById(user.getId()).orElseThrow();
	}

	private String bearerTokenOf(User user) {
		return "Bearer " + this.jwtTokenService.issueAccessToken(user).getTokenValue();
	}

}
