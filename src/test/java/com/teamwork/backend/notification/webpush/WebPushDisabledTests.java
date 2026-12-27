package com.teamwork.backend.notification.webpush;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = { "WEB_PUSH_ENABLED=false", "WEB_PUSH_VAPID_PRIVATE_KEY=invalid-test-value" })
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class WebPushDisabledTests {

	@Autowired
	private ApplicationContext context;

	@Autowired
	private UserRepository users;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private JwtTokenService tokens;

	@Autowired
	private MockMvc mvc;

	@Test
	void disabledSkipsSenderAndFieldValidationButStillParsesJsonAndDeletes() throws Exception {
		assertThat(this.context.getBeansOfType(WebPushTransport.class)).isEmpty();
		assertThat(this.context.getBeansOfType(NotificationWebPushListener.class)).isEmpty();
		User user = this.users.save(new User("Tài khoản Web Push tắt", "web-push-off@example.test", "test-hash"));
		String bearer = "Bearer " + this.tokens.issueAccessToken(user).getTokenValue();
		String endpoint = "https://fcm.googleapis.com/wp/test-disabled";
		long id = this.jdbc.queryForObject("""
				INSERT INTO web_push_subscriptions (user_id, endpoint, endpoint_key, p256dh, auth)
				VALUES (?, ?, ?, ?, ?) RETURNING id
				""", Long.class, user.getId(), endpoint, endpoint, WebPushTestKeys.BROWSER_PUBLIC, WebPushTestKeys.AUTH);
		this.mvc.perform(get("/api/web-push/config").header(AUTHORIZATION, bearer))
			.andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false))
			.andExpect(jsonPath("$.publicKey").value(nullValue()));
		this.mvc.perform(post("/api/web-push/subscriptions").header(AUTHORIZATION, bearer)
				.contentType(MediaType.APPLICATION_JSON).content("{\"expirationTime\":\"1\"}"))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		this.mvc.perform(post("/api/web-push/subscriptions").header(AUTHORIZATION, bearer)
				.contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("WEB_PUSH_DISABLED"))
			.andExpect(jsonPath("$.errors").doesNotExist());
		this.mvc.perform(delete("/api/web-push/subscriptions/{id}", id).header(AUTHORIZATION, bearer))
			.andExpect(status().isNoContent());
		this.mvc.perform(delete("/api/web-push/subscriptions/{id}", id).header(AUTHORIZATION, bearer))
			.andExpect(status().isNotFound());
	}

}
