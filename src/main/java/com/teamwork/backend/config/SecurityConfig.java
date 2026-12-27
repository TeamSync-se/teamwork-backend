package com.teamwork.backend.config;

import com.teamwork.backend.common.error.ApiProblems;
import com.teamwork.backend.common.error.CommonErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cấu hình Spring Security chung (mục 3 của {@code docs/api/conventions.md}): mọi API, trừ
 * {@code /api/auth/**} và {@code /api/health}, phải gửi header {@code Authorization: Bearer <token>}. Token do
 * {@code POST /api/auth/login} phát hành; khóa ký nằm ở {@link JwtConfig}.
 * <p>
 * Đường dẫn bắt tay WebSocket {@code /ws} cũng được mở ở tầng HTTP để trình duyệt kết nối được mà không cần header
 * {@code Authorization} khi nâng cấp giao thức; token JWT sẽ được kiểm tra ở khung STOMP {@code CONNECT}.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

	/**
	 * API không cần đăng nhập. Mở cho mọi phương thức, không chỉ phương thức API thật sự nhận: gọi sai phương thức
	 * thì nhận 405 thay vì 401 (quy ước API mục 4).
	 */
	private static final RequestMatcher PUBLIC_ENDPOINTS = new OrRequestMatcher(
			PathPatternRequestMatcher.pathPattern("/api/auth/**"), PathPatternRequestMatcher.pathPattern("/api/health"),
			PathPatternRequestMatcher.pathPattern("/ws"));

	private static final RequestMatcher DOCS_ENDPOINTS = new OrRequestMatcher(
			PathPatternRequestMatcher.pathPattern("/swagger-ui"),
			PathPatternRequestMatcher.pathPattern("/swagger-ui/**"),
			PathPatternRequestMatcher.pathPattern("/v3/api-docs"),
			PathPatternRequestMatcher.pathPattern("/v3/api-docs.yaml"),
			PathPatternRequestMatcher.pathPattern("/v3/api-docs/swagger-config"));

	// Web MVC có thể phục vụ bản WebJar thô kể cả khi springdoc đã tắt UI.
	private static final RequestMatcher DOCS_ALTERNATE_PATHS = new OrRequestMatcher(
			PathPatternRequestMatcher.pathPattern("/swagger-ui.html"),
			PathPatternRequestMatcher.pathPattern("/webjars/swagger-ui/**"));

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, JsonMapper jsonMapper,
			@Value("${app.api-docs.enabled:false}") boolean docsEnabled) throws Exception {
		SecurityErrorHandler errorHandler = new SecurityErrorHandler(jsonMapper);
		RequestMatcher publicEndpoints = docsEnabled ? new OrRequestMatcher(PUBLIC_ENDPOINTS, DOCS_ENDPOINTS)
				: PUBLIC_ENDPOINTS;
		RequestMatcher unavailableDocs = docsEnabled ? DOCS_ALTERNATE_PATHS
				: new OrRequestMatcher(DOCS_ENDPOINTS, DOCS_ALTERNATE_PATHS);
		http
			// Bộ lọc CORS đứng trước bước xác thực, nên request kiểm tra trước (preflight) không cần token
			// và response 401 vẫn có header CORS để frontend đọc được mã lỗi.
			.cors(Customizer.withDefaults())
			// Token đi trong header, không dùng cookie phiên, nên không cần CSRF và không tạo session.
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement((session) -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			// Backend không có API đăng xuất: frontend tự xóa token (docs/api/auth.md mục 4).
			.logout(AbstractHttpConfigurer::disable)
			.authorizeHttpRequests((requests) -> requests
				.requestMatchers(publicEndpoints).permitAll()
				.anyRequest().authenticated())
			.oauth2ResourceServer((resourceServer) -> resourceServer
				.jwt(Customizer.withDefaults())
				.bearerTokenResolver(bearerTokenResolver(publicEndpoints))
				.authenticationEntryPoint(errorHandler)
				.accessDeniedHandler(errorHandler))
			.exceptionHandling((exceptions) -> exceptions
				.authenticationEntryPoint(errorHandler)
				.accessDeniedHandler(errorHandler));
		// Chặn cả tài nguyên tĩnh và đường dẫn mặc định sau khi xác thực.
		http.addFilterAfter((request, response, chain) -> {
			HttpServletRequest httpRequest = (HttpServletRequest) request;
			if (unavailableDocs.matches(httpRequest)) {
				errorHandler.write((HttpServletResponse) response,
						ApiProblems.of(CommonErrorCode.NOT_FOUND, httpRequest.getRequestURI()));
				return;
			}
			chain.doFilter(request, response);
		}, AuthorizationFilter.class);
		return http.build();
	}

	/**
	 * Bỏ qua header {@code Authorization} ở API công khai. Nếu không, token cũ hoặc hỏng còn nằm trong cookie của
	 * frontend làm chính API đăng nhập trả 401, và người dùng không đăng nhập lại được.
	 */
	private static BearerTokenResolver bearerTokenResolver(RequestMatcher publicEndpoints) {
		DefaultBearerTokenResolver headerResolver = new DefaultBearerTokenResolver();
		return (request) -> publicEndpoints.matches(request) ? null : headerResolver.resolve(request);
	}

	/** Băm mật khẩu bằng BCrypt (NFR-01, QĐ01). BCrypt chỉ nhận tối đa 72 byte; xem {@code @PasswordLength}. */
	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

}
