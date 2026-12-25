package com.teamwork.backend.config;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "API_DOCS_ENABLED=false")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OpenApiDisabledTests {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JwtTokenService tokens;

	@Autowired
	private UserRepository users;

	private String authorization;

	@BeforeAll
	void createValidToken() {
		User user = this.users.save(new User("Swagger test", "docs-disabled@example.com", "test-only"));
		this.authorization = "Bearer " + this.tokens.issueAccessToken(user).getTokenValue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "/swagger-ui", "/swagger-ui.html", "/swagger-ui/index.html",
			"/swagger-ui/swagger-ui-bundle.js", "/swagger-ui/swagger-initializer.js", "/v3/api-docs",
			"/v3/api-docs/swagger-config", "/v3/api-docs.yaml", "/webjars/swagger-ui/index.html",
			"/webjars/swagger-ui/5.35.1/index.html" })
	void doesNotServeDocumentationEvenWithValidToken(String path) throws Exception {
		this.mvc.perform(get(path)).andExpect(status().isUnauthorized())
			.andExpect(content().contentType(APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		this.mvc.perform(get(path).header(AUTHORIZATION, this.authorization))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.path").doesNotExist())
			.andExpect(jsonPath("$.instance").value(path))
			.andExpect(jsonPath("$.timestamp").isString());
	}

	@Test
	void apiStillAuthenticatesWithDocsDisabled() throws Exception {
		this.mvc.perform(get("/api/health")).andExpect(status().isOk());
		this.mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
		this.mvc.perform(get("/api/users/me").header(AUTHORIZATION, this.authorization)).andExpect(status().isOk());
	}

}
