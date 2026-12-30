package com.teamwork.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.networknt.schema.InputFormat;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import com.teamwork.backend.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "API_DOCS_ENABLED=true")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OpenApiEnabledTests {

	private static final String GROUP = "/api/groups/{groupId}";

	private static final String TASK = GROUP + "/tasks/{taskId}";

	@Autowired
	private MockMvc mvc;

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping mappings;

	@Autowired
	private JsonMapper json;

	private byte[] document;

	private JsonNode spec;

	@BeforeAll
	void readGeneratedSpec() throws Exception {
		this.document = this.mvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith(APPLICATION_JSON))
			.andReturn().getResponse().getContentAsByteArray();
		this.spec = this.json.readTree(this.document);
	}

	@Test
	void uiUsesTeamSyncSpecAndServesItsAssetsWithoutToken() throws Exception {
		this.mvc.perform(get("/swagger-ui"))
			.andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/swagger-ui/index.html"));
		this.mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk())
			.andExpect(content().string(containsString("swagger-ui-bundle.js")));
		this.mvc.perform(get("/swagger-ui/swagger-ui-bundle.js")).andExpect(status().isOk())
			.andExpect(content().string(containsString("SwaggerUIBundle")));
		this.mvc.perform(get("/swagger-ui/swagger-ui.css")).andExpect(status().isOk())
			.andExpect(content().string(containsString(".swagger-ui")));
		this.mvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isOk())
			.andExpect(jsonPath("$.url").value("/v3/api-docs"))
			.andExpect(jsonPath("$.persistAuthorization").value(false))
			.andExpect(content().string(not(containsString("petstore"))));
		this.mvc.perform(get("/v3/api-docs.yaml")).andExpect(status().isOk())
			.andExpect(content().string(containsString("title: TeamSync API")));
	}

	@Test
	void exportedDocumentConformsToOpenApi31(@TempDir Path directory) throws Exception {
		Path exported = Files.write(directory.resolve("openapi.json"), this.document);
		// Lược đồ chính thức của OpenAPI Initiative tại https://spec.openapis.org/oas/3.1/schema/2025-09-15.
		var registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
		try (var input = new ClassPathResource("openapi/openapi-3.1-schema.json").getInputStream()) {
			var openApi = registry.getSchema(new String(input.readAllBytes(), StandardCharsets.UTF_8),
					InputFormat.JSON);
			var exportedJson = Files.readString(exported);
			assertThat(openApi.validate(exportedJson, InputFormat.JSON)).isEmpty();
			assertThat(this.json.readTree(exportedJson)).isEqualTo(this.spec);
		}
		assertThat(this.spec.path("info").path("title").asString()).isEqualTo("TeamSync API");
		assertThat(this.spec.path("info").path("version").asString()).isNotBlank();
		assertThat(this.spec.path("info").path("description").asString()).isNotBlank();
		assertThat(this.spec.at("/servers/0/url").asString()).isEqualTo("/");
		assertThat(this.spec.findValuesAsString("$ref")).isNotEmpty().allSatisfy(ref -> {
			assertThat(ref).startsWith("#/");
			assertThat(this.spec.at(ref.substring(1)).isMissingNode()).as(ref).isFalse();
		});
	}

	@Test
	void documentsAllExplicitRestMappingsExactlyOnceWithTheirSuccessStatus() {
		Map<String, Integer> observed = new HashMap<>();
		Set<String> operationIds = new HashSet<>();
		Map<String, Integer> expected = new HashMap<>();
		this.mappings.getHandlerMethods().forEach((mapping, handler) -> {
			var responseStatus = AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(), ResponseStatus.class);
			int success = responseStatus == null ? 200 : responseStatus.code().value();
			// Đối chiếu HTTP method được controller khai báo, không tính HEAD/OPTIONS ngầm của MVC.
			mapping.getPatternValues().stream().filter(path -> path.startsWith("/api/"))
				.forEach(path -> {
					assertThat(mapping.getMethodsCondition().getMethods()).as(path).isNotEmpty();
					mapping.getMethodsCondition().getMethods().forEach(method -> expected.put(path + " " + method, success));
				});
		});
		this.spec.path("paths").properties().forEach(path -> path.getValue().properties().forEach(method -> {
			JsonNode operation = method.getValue();
			String key = path.getKey() + " " + method.getKey().toUpperCase(Locale.ROOT);
			Integer success = expected.get(key);
			assertThat(success).as(key).isNotNull();
			JsonNode response = operation.path("responses").path(success.toString());
			assertThat(response.isMissingNode()).as(key + " " + success).isFalse();
			if (success == 204) {
				assertThat(response.has("content")).as(key).isFalse();
			}
			else {
				assertThat(response.at("/content/application~1json/schema").isMissingNode()).as(key).isFalse();
			}
			assertThat(operationIds.add(operation.path("operationId").asString())).as(key).isTrue();
			assertThat(operation.path("operationId").asString()).isNotBlank();
			assertThat(operation.path("summary").asString()).isNotBlank();
			assertThat(operation.path("tags").size()).isEqualTo(1);
			operation.path("parameters").valueStream().forEach(parameter -> {
				if ("query".equals(parameter.path("in").asString())) {
					assertThat(parameter.path("name").asString()).isNotIn("currentUserId", "userId");
				}
			});
			observed.put(key, success);
		}));
		assertThat(observed).containsExactlyInAnyOrderEntriesOf(expected);
		assertThat(operation(GROUP + "/members/{userId}", "delete").path("parameters")
			.valueStream().map(parameter -> parameter.path("name").asString())).contains("groupId", "userId");
	}

	@Test
	void documentsPatchAlternativesAndExamples() {
		checkPatch("UpdateGroupRequest", GROUP, "name", "description");
		checkPatch("UpdateTaskRequest", TASK, "title", "description", "dueDate");
		assertThat(schema("UpdateTaskRequest").at("/properties/dueDate/format").asString()).isEqualTo("date");
		assertThat(schema("UpdateTaskRequest").at("/properties/title/maxLength").asInt()).isEqualTo(255);
		JsonNode dueDateExample = operation(TASK, "patch").at("/requestBody/content/application~1json/examples")
			.path("dueDate null bị từ chối").path("value");
		assertThat(dueDateExample.path("dueDate").isNull()).isTrue();
		var validator = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
			.getSchema(schema("UpdateTaskRequest").toString(), InputFormat.JSON);
		assertThat(validator.validate(dueDateExample.toString(), InputFormat.JSON)).isNotEmpty();
	}

	@Test
	void documentsMeetingSlotRulesAndDashboardTaskStatuses() {
		assertThat(operation(GROUP + "/meetings", "post").path("description").asString())
			.contains("trùng cả thời điểm bắt đầu và kết thúc", "chuẩn hóa UTC", "giao nhau một phần vẫn hợp lệ");
		JsonNode startTime = schema("TimeSlotRequest").at("/properties/startTime");
		assertThat(startTime.path("format").asString()).isEqualTo("date-time");
		assertThat(startTime.path("description").asString()).contains("múi giờ hoặc offset", "tương lai");
		assertThat(schema("DashboardTaskResponse").at("/properties/status/enum").valueStream().map(JsonNode::asString))
			.containsExactlyInAnyOrder("TODO", "IN_PROGRESS");
	}

	@Test
	void documentsGroupMemberTaskStatsEndpoint() {
		JsonNode statsOp = operation(GROUP + "/member-task-stats", "get");
		assertThat(statsOp.path("tags").valueStream().map(JsonNode::asString)).containsExactly("Dashboard cá nhân");
		assertThat(statsOp.path("summary").asString()).isNotBlank();
		assertThat(statsOp.at("/responses/200/content/application~1json/schema/$ref").asString())
			.isEqualTo("#/components/schemas/GroupMemberTaskStatsResponse");
		for (String statusCode : List.of("400", "401", "404")) {
			assertThat(statsOp.at("/responses/" + statusCode + "/content/application~1problem+json/schema/$ref").asString())
				.as(statusCode)
				.isEqualTo("#/components/schemas/ApiProblem");
		}
		assertThat(schema("GroupMemberTaskStatsResponse").path("required").valueStream().map(JsonNode::asString))
			.containsExactlyInAnyOrder("groupId", "summary", "members");
		assertThat(schema("TaskStatsSummaryResponse").path("required").valueStream().map(JsonNode::asString))
			.containsExactlyInAnyOrder("totalTasks", "todoCount", "inProgressCount", "doneCount", "overdueCount");
		assertThat(schema("MemberTaskStatsResponse").path("required").valueStream().map(JsonNode::asString))
			.containsExactlyInAnyOrder("userId", "fullName", "role", "totalTasks", "todoCount", "inProgressCount",
					"doneCount", "overdueCount");
		assertThat(schema("MemberTaskStatsResponse").at("/properties/role/enum").valueStream().map(JsonNode::asString))
			.containsExactlyInAnyOrder("LEADER", "MEMBER");
	}

	@Test
	void documentsMeetingConflictEndpointsAndSlotConstraints() {
		JsonNode checkOp = operation(GROUP + "/meeting-conflict-checks", "post");
		assertThat(checkOp.path("tags").valueStream().map(JsonNode::asString)).containsExactly("Cuộc họp");
		assertThat(checkOp.path("summary").asString()).isNotBlank();
		assertThat(checkOp.at("/responses/200/content/application~1json/schema/$ref").asString())
			.isEqualTo("#/components/schemas/MeetingConflictCheckResponse");
		assertThat(checkOp.at("/responses/400/content/application~1problem+json/schema/oneOf").size()).isEqualTo(2);
		assertThat(checkOp.at("/responses/400/description").asString())
			.contains("BAD_REQUEST", "VALIDATION_ERROR", "INVALID_TIME_SLOT", "INVALID_PARTICIPANT");
		assertThat(checkOp.at("/responses/404/content/application~1problem+json/schema/$ref").asString())
			.isEqualTo("#/components/schemas/ApiProblem");

		JsonNode checkRequest = schema("CheckMeetingConflictsRequest");
		assertThat(checkRequest.at("/properties/timeSlots/minItems").asInt()).isEqualTo(1);
		assertThat(checkRequest.at("/properties/timeSlots/maxItems").asInt()).isEqualTo(20);
		assertThat(checkRequest.at("/properties/invitedUserIds/type").valueStream().map(JsonNode::asString))
			.containsExactlyInAnyOrder("array", "null");
		assertThat(checkRequest.path("required").valueStream().map(JsonNode::asString))
			.containsExactly("timeSlots");

		JsonNode existingOp = operation(GROUP + "/meetings/{meetingId}/conflicts", "get");
		assertThat(existingOp.path("tags").valueStream().map(JsonNode::asString)).containsExactly("Cuộc họp");
		assertThat(existingOp.path("summary").asString()).isNotBlank();
		assertThat(existingOp.at("/responses/200/content/application~1json/schema/$ref").asString())
			.isEqualTo("#/components/schemas/MeetingConflictsResponse");
		assertThat(existingOp.at("/responses/400/content/application~1problem+json/schema/$ref").asString())
			.isEqualTo("#/components/schemas/ApiProblem");
		assertThat(existingOp.at("/responses/404/content/application~1problem+json/schema/$ref").asString())
			.isEqualTo("#/components/schemas/ApiProblem");

		JsonNode conflictItem = schema("MeetingConflictItemResponse");
		assertThat(conflictItem.path("required").valueStream().map(JsonNode::asString))
			.containsExactlyInAnyOrder("user", "conflictingMeetingId", "conflictingMeetingTitle",
					"confirmedStartTime", "confirmedEndTime");
		assertThat(conflictItem.at("/properties/confirmedStartTime/format").asString()).isEqualTo("date-time");
		assertThat(conflictItem.at("/properties/confirmedEndTime/format").asString()).isEqualTo("date-time");
	}

	@Test
	void documentsWebPushRegistrationAndItsTwoSuccessStatuses() {
		JsonNode register = operation("/api/web-push/subscriptions", "post");
		for (String status : List.of("200", "201")) {
			assertThat(register.at("/responses/" + status + "/content/application~1json/schema/$ref").asString())
				.isEqualTo("#/components/schemas/WebPushSubscriptionResponse");
		}
		assertThat(register.at("/responses/400/content/application~1problem+json/schema/oneOf").size()).isEqualTo(2);
		assertThat(register.at("/responses/409/description").asString()).contains("PUSH_SUBSCRIPTION_CONFLICT");
		assertThat(register.at("/responses/503/description").asString()).contains("WEB_PUSH_DISABLED");
		assertThat(operation("/api/web-push/subscriptions/{subscriptionId}", "delete").at("/responses/204").isObject())
			.isTrue();
		assertThat(schema("WebPushConfigResponse").at("/properties/publicKey/type").valueStream().map(JsonNode::asString))
			.containsExactlyInAnyOrder("string", "null");
	}

	@Test
	void documentsInvitationExpiryListAndRevocation() {
		JsonNode invitations = operation(GROUP + "/invitations", "get");
		assertThat(invitations.at("/responses/200/content/application~1json/schema/items/$ref").asString())
			.isEqualTo("#/components/schemas/GroupInvitationResponse");
		assertThat(invitations.at("/responses/403/description").asString()).contains("FORBIDDEN");
		JsonNode revoke = operation(GROUP + "/invitations/{invitationId}/revoke", "post");
		assertThat(revoke.has("requestBody")).isFalse();
		assertThat(revoke.at("/responses/204").isObject()).isTrue();
		assertThat(revoke.at("/responses/403/description").asString()).contains("FORBIDDEN");
		for (JsonNode action : List.of(revoke, operation("/api/invitations/{invitationId}/accept", "post"),
				operation("/api/invitations/{invitationId}/decline", "post"))) {
			assertThat(action.at("/responses/409/description").asString())
				.contains("INVITATION_NOT_PENDING", "INVITATION_EXPIRED");
			assertThat(action.at("/responses/409/content/application~1problem+json/schema/$ref").asString())
				.isEqualTo("#/components/schemas/ApiProblem");
		}
		for (String type : List.of("GroupInvitationResponse", "ReceivedInvitationResponse", "SentInvitationResponse")) {
			assertThat(schema(type).at("/properties/expiresAt/format").asString()).as(type).isEqualTo("date-time");
		}
		assertThat(schema("GroupInvitationResponse").at("/properties/role/enum").valueStream().map(JsonNode::asString))
			.containsExactly("MEMBER");
		assertThat(schema("SentInvitationResponse").at("/properties/status/enum").valueStream().map(JsonNode::asString))
			.containsExactly("PENDING");
	}

	@Test
	void documentsAuthenticationPaginationMultipartAndProblemDetails() {
		assertThat(this.spec.at("/components/securitySchemes/bearerAuth/scheme").asString()).isEqualTo("bearer");
		assertThat(this.spec.at("/components/securitySchemes/bearerAuth/bearerFormat").asString()).isEqualTo("JWT");
		assertThat(this.spec.at("/security/0").has("bearerAuth")).isTrue();
		assertThat(operation("/api/health", "get").path("security").isEmpty()).isTrue();
		assertThat(operation("/api/auth/register", "post").path("security").isEmpty()).isTrue();
		assertThat(operation("/api/auth/login", "post").path("security").isEmpty()).isTrue();
		assertThat(operation("/api/auth/forgot-password", "post").path("security").isEmpty()).isTrue();
		assertThat(operation("/api/auth/reset-password", "post").path("security").isEmpty()).isTrue();
		assertThat(operation("/api/users/me", "get").has("security")).isFalse();
		assertThat(operation("/api/users/me/password", "put").has("security")).isFalse();
		JsonNode register = schema("RegisterRequest");
		assertThat(register.path("required").valueStream().map(JsonNode::asString))
			.containsExactlyInAnyOrder("fullName", "email", "password", "confirmPassword");
		JsonNode password = register.at("/properties/password");
		assertThat(password.path("writeOnly").asBoolean()).isTrue();
		assertThat(password.has("minLength")).isFalse();
		assertThat(password.has("maxLength")).isFalse();
		assertThat(password.path("description").asString()).contains("8 đến 64 đơn vị UTF-16", "72 byte UTF-8");
		assertThat(register.at("/properties/confirmPassword/writeOnly").asBoolean()).isTrue();
		assertThat(schema("LoginRequest").at("/properties/password/writeOnly").asBoolean()).isTrue();
		assertThat(schema("LoginRequest").at("/properties/password/maxLength").isMissingNode()).isTrue();
		assertThat(schema("LoginResponse").path("properties").has("accessToken")).isTrue();
		JsonNode taskList = operation(GROUP + "/tasks", "get");
		var query = taskList.path("parameters").valueStream().filter(parameter -> "query".equals(parameter.path("in").asString()))
			.collect(Collectors.toMap(parameter -> parameter.path("name").asString(), parameter -> parameter.path("schema")));
		assertThat(query.get("page").path("default").asInt()).isZero();
		assertThat(query.get("size").path("default").asInt()).isEqualTo(20);
		assertThat(query.get("size").path("maximum").asInt()).isEqualTo(100);
		assertThat(query.get("status").path("enum").valueStream().map(JsonNode::asString))
			.containsExactlyInAnyOrder("TODO", "IN_PROGRESS", "DONE");
		JsonNode pageRef = taskList.at("/responses/200/content/application~1json/schema/$ref");
		assertThat(this.spec.at(pageRef.asString().substring(1)).path("required").valueStream().map(JsonNode::asString))
			.containsExactlyInAnyOrder("items", "page", "size", "totalItems", "totalPages");
		assertThat(schema("TaskDetailResponse").at("/properties/createdAt/format").asString()).isEqualTo("date-time");
		assertThat(schema("TaskDetailResponse").path("required").valueStream().map(JsonNode::asString)).contains("description");

		JsonNode upload = operation(GROUP + "/resources", "post");
		assertThat(upload.at("/requestBody/content/multipart~1form-data/schema/$ref").asString())
			.isEqualTo("#/components/schemas/ResourceUploadForm");
		JsonNode parts = schema("ResourceUploadForm");
		assertThat(parts.path("properties").propertyStream().map(Map.Entry::getKey)).containsExactlyInAnyOrder("file", "description");
		assertThat(parts.path("required").valueStream().map(JsonNode::asString)).containsExactly("file");
		assertThat(parts.at("/properties/file/format").asString()).isEqualTo("binary");
		assertThat(upload.at("/responses/400/content/application~1problem+json/schema/oneOf").size()).isEqualTo(2);
		assertThat(schema("ValidationProblem").path("required").valueStream().map(JsonNode::asString)).contains("code", "timestamp", "errors");
		assertThat(schema("ApiProblem").at("/not/required/0").asString()).isEqualTo("errors");
		assertThat(schema("ValidationFieldError").at("/properties/field/type").valueStream().map(JsonNode::asString)).contains("null");
		assertThat(schema("AiSummaryResponse").at("/properties/targetType/enum").valueStream().anyMatch(JsonNode::isNull)).isTrue();
		assertThat(schema("CreateMeetingRequest").at("/properties/timeSlots/minItems").asInt()).isEqualTo(1);
		assertThat(operation("/api/notifications", "get").path("parameters").valueStream()
			.filter(parameter -> "isRead".equals(parameter.path("name").asString()))
			.map(parameter -> parameter.at("/schema/type").asString())).containsExactly("boolean");
	}

	@Test
	void documentsNonBlankFieldsInTheGeneratedRequestSchemas() {
		var registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
		Map.of(
				"CreateGroupRequest", List.of("name"),
				"CreateMeetingRequest", List.of("title"),
				"CreateTaskRequest", List.of("title"),
				"CreateInvitationRequest", List.of("email"),
				"SendMessageRequest", List.of("content"),
				"SendThreadMessageRequest", List.of("content"),
				"RegisterRequest", List.of("fullName", "email"),
				"LoginRequest", List.of("email"),
				"UpdateUserRequest", List.of("fullName"),
				"UpdateGroupRequest", List.of("name")).forEach((request, fields) -> fields.forEach(field -> {
					JsonNode property = schema(request).path("properties").path(field);
					assertThat(property.path("minLength").asInt()).as("%s.%s", request, field).isEqualTo(1);
					var validator = registry.getSchema(property.toString(), InputFormat.JSON);
					for (String blank : List.of("", " \t", "\u2003")) {
						assertThat(validator.validate(this.json.writeValueAsString(blank), InputFormat.JSON))
							.as("%s.%s", request, field).isNotEmpty();
					}
					assertThat(validator.validate("\"demo@example.com\"", InputFormat.JSON))
						.as("%s.%s", request, field).isEmpty();
				}));
	}

	@Test
	void documentsInternalErrorsForReadingResourcesAndMessages() {
		for (String suffix : List.of("/resources", "/resources/{resourceId}", "/resources/{resourceId}/download-url",
				"/messages", "/thread-messages")) {
			String path = GROUP + suffix;
			JsonNode error = operation(path, "get").at("/responses/500");
			assertThat(error.path("description").asString()).as(path).contains("INTERNAL_ERROR");
			assertThat(error.at("/content/application~1problem+json/schema/$ref").asString())
				.as(path).isEqualTo("#/components/schemas/ApiProblem");
		}
	}

	@Test
	@Transactional
	void registrationSchemaAcceptsPasswordAtUtf16Minimum() throws Exception {
		String password = "😀".repeat(4);
		String request = this.json.writeValueAsString(Map.of("email", "swagger-utf16@example.com",
				"fullName", "Tài khoản thử Swagger", "password", password, "confirmPassword", password));
		var registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
		var validator = registry.getSchema(schema("RegisterRequest").toString(), InputFormat.JSON);
		assertThat(validator.validate(request, InputFormat.JSON)).isEmpty();
		this.mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON).content(request))
			.andExpect(status().isCreated());
	}

	@Test
	@Transactional
	void enablingDocsLeavesBusinessAuthenticationAndGroupAccessIntact() throws Exception {
		this.mvc.perform(get("/api/health")).andExpect(status().isOk());
		this.mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
		this.mvc.perform(get("/api/users/me").header(AUTHORIZATION, "Bearer sai")).andExpect(status().isUnauthorized());
		String owner = registerAndLogin("swagger-owner@example.com");
		String outsider = registerAndLogin("swagger-outsider@example.com");
		var created = this.mvc.perform(post("/api/groups").header(AUTHORIZATION, owner)
				.contentType(APPLICATION_JSON).content("{\"name\":\"Nhóm kiểm thử Swagger\",\"description\":\"Mô tả\"}"))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsByteArray();
		long groupId = this.json.readTree(created).path("id").asLong();
		this.mvc.perform(get(GROUP, groupId).header(AUTHORIZATION, owner)).andExpect(status().isOk());
		this.mvc.perform(get(GROUP, groupId).header(AUTHORIZATION, outsider)).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		this.mvc.perform(patch(GROUP, groupId).header(AUTHORIZATION, owner).contentType(APPLICATION_JSON).content("{}"))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[0].field").value(nullValue()));
		this.mvc.perform(patch(GROUP, groupId).header(AUTHORIZATION, owner).contentType(APPLICATION_JSON)
				.content("{\"description\":null}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.description").value(nullValue()));
	}

	private void checkPatch(String schemaName, String path, String... fields) {
		JsonNode schema = schema(schemaName);
		assertThat(schema.path("properties").propertyStream().map(Map.Entry::getKey)).containsExactlyInAnyOrder(fields);
		assertThat(schema.path("anyOf").valueStream().map(value -> value.at("/required/0").asString()))
			.containsExactlyInAnyOrder(fields);
		assertThat(schema.at("/properties/description/type").valueStream().map(JsonNode::asString)).contains("null");
		assertThat(schema.path("properties").path(fields[0]).path("type").asString()).isEqualTo("string");
		JsonNode examples = operation(path, "patch").at("/requestBody/content/application~1json/examples");
		assertThat(examples.path("Xóa mô tả").path("value").path("description").isNull()).isTrue();
		assertThat(examples.path("Body rỗng bị từ chối").path("value").size()).isZero();
		assertThat(examples.path(fields[0] + " null bị từ chối").path("value").path(fields[0]).isNull()).isTrue();
		var validator = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
			.getSchema(schema.toString(), InputFormat.JSON);
		assertThat(validator.validate("{\"description\":null}", InputFormat.JSON)).isEmpty();
		assertThat(validator.validate("{}", InputFormat.JSON)).isNotEmpty();
		assertThat(validator.validate("{\"unsupported\":true}", InputFormat.JSON)).isNotEmpty();
		assertThat(validator.validate("{\"" + fields[0] + "\":null}", InputFormat.JSON)).isNotEmpty();
		for (String blank : List.of("", " \t", "\u2003")) {
			String request = this.json.writeValueAsString(Map.of(fields[0], blank));
			assertThat(validator.validate(request, InputFormat.JSON)).isNotEmpty();
		}
	}

	private String registerAndLogin(String email) throws Exception {
		this.mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON).content(this.json.writeValueAsString(
				Map.of("email", email, "fullName", "Tài khoản thử Swagger", "password", "test-docs-pass",
						"confirmPassword", "test-docs-pass")))).andExpect(status().isCreated());
		var result = this.mvc.perform(post("/api/auth/login").contentType(APPLICATION_JSON)
				.content(this.json.writeValueAsString(Map.of("email", email, "password", "test-docs-pass"))))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
		return "Bearer " + this.json.readTree(result).path("accessToken").asString();
	}

	private JsonNode schema(String name) {
		return this.spec.path("components").path("schemas").path(name);
	}

	private JsonNode operation(String path, String method) {
		return this.spec.path("paths").path(path).path(method);
	}

}
