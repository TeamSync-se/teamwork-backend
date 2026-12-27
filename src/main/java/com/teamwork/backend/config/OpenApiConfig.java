package com.teamwork.backend.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.teamwork.backend.common.error.FieldValidationException;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.ComposedSchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.customizers.PropertyCustomizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.RequestBody;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.api-docs.enabled", havingValue = "true")
class OpenApiConfig {

	private static final String BEARER = "bearerAuth";

	private static final String PROBLEM = "ApiProblem";

	private static final String VALIDATION_PROBLEM = "ValidationProblem";

	private static final String FIELD_ERROR = "ValidationFieldError";

	private static final String SCHEMA_PREFIX = "#/components/schemas/";

	// JSON Schema tìm một ký tự không thuộc tập khoảng trắng của String.isBlank().
	private static final String NON_BLANK = "[^\\u0009-\\u000D\\u001C-\\u0020\\u1680"
			+ "\\u2000-\\u2006\\u2008-\\u200A\\u2028\\u2029\\u205F\\u3000]";

	@Bean
	OpenAPI teamSyncOpenApi() {
		return new OpenAPI()
			.info(new Info().title("TeamSync API").version("1.0")
				.description("API REST quản lý cộng tác nhóm. Xem hợp đồng từng phân hệ trong docs/api/."))
			.servers(List.of(new Server().url("/").description("Backend đang mở tài liệu")))
			.components(new Components()
				.addSecuritySchemes(BEARER, new SecurityScheme()
					.type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
					.description("Nhập accessToken nhận từ POST /api/auth/login, bỏ tiền tố Bearer."))
				.addSchemas(PROBLEM, problemSchema(false))
				.addSchemas(VALIDATION_PROBLEM, problemSchema(true))
				.addSchemas(FIELD_ERROR, new ObjectSchema()
					.addProperty("field", new StringSchema().types(Set.of("string", "null")))
					.addProperty("message", new StringSchema()).required(List.of("field", "message"))))
			.addSecurityItem(new SecurityRequirement().addList(BEARER));
	}

	@Bean
	OperationCustomizer documentProblemResponses() {
		return (operation, handler) -> {
			boolean authenticated = operation.getSecurity() == null || !operation.getSecurity().isEmpty();
			if (authenticated) {
				operation.getResponses().putIfAbsent("401",
						new ApiResponse().description("UNAUTHORIZED — thiếu JWT, JWT sai hoặc hết hạn."));
			}
			boolean json = Arrays.stream(handler.getMethodParameters())
				.anyMatch(parameter -> parameter.hasParameterAnnotation(RequestBody.class));
			boolean multipart = operation.getRequestBody() != null && operation.getRequestBody().getContent() != null
					&& operation.getRequestBody().getContent().containsKey("multipart/form-data");
			if (json || multipart) {
				String mediaType = multipart ? "multipart/form-data" : "application/json";
				operation.getResponses().putIfAbsent("415",
						new ApiResponse().description("UNSUPPORTED_MEDIA_TYPE — nội dung phải là " + mediaType + "."));
			}
			boolean validation = multipart || Arrays.stream(handler.getMethodParameters())
				.anyMatch(parameter -> parameter.hasParameterAnnotation(Valid.class)
						|| parameter.hasParameterAnnotation(Min.class))
					|| Arrays.asList(handler.getMethod().getExceptionTypes()).contains(FieldValidationException.class);
			operation.getResponses().forEach((status, response) -> {
				if (status.matches("[45][0-9]{2}")) {
					Schema<?> schema = "400".equals(status) && validation
							? new ComposedSchema().oneOf(List.of(reference(PROBLEM), reference(VALIDATION_PROBLEM)))
							: reference(PROBLEM);
					response.setContent(new Content().addMediaType("application/problem+json", new MediaType().schema(schema)));
				}
			});
			return operation;
		};
	}

	@Bean
	PropertyCustomizer documentNotBlankProperties() {
		return (schema, type) -> {
			if (schema != null && type.getCtxAnnotations() != null && Arrays.stream(type.getCtxAnnotations())
				.anyMatch(annotation -> annotation.annotationType() == NotBlank.class)) {
				schema.setPattern(NON_BLANK);
			}
			return schema;
		};
	}

	@Bean
	OpenApiCustomizer documentWireSchemas() {
		return api -> {
			addPatchAlternatives(api, "UpdateGroupRequest", "name", List.of("name", "description"));
			addPatchAlternatives(api, "UpdateTaskRequest", "title", List.of("title", "description", "dueDate"));
			for (String requestName : List.of("CreateMeetingRequest", "CheckMeetingConflictsRequest")) {
				Schema<?> meeting = api.getComponents().getSchemas().get(requestName);
				// Springdoc giữ minItems=0 từ @Size(max=20), dù trường cũng có @NotEmpty.
				if (meeting != null && meeting.getProperties() != null && meeting.getProperties().get("timeSlots") != null) {
					meeting.getProperties().get("timeSlots").setMinItems(1);
				}
			}
			api.getComponents().getSchemas().values().forEach(OpenApiConfig::normalizePropertySchemas);
			Set<String> visited = new HashSet<>();
			api.getPaths().values().stream()
				.flatMap(path -> path.readOperations().stream())
				.flatMap(operation -> operation.getResponses().entrySet().stream())
				.filter(response -> response.getKey().startsWith("2") && response.getValue().getContent() != null)
				.flatMap(response -> response.getValue().getContent().values().stream())
				.forEach(media -> requireResponseProperties(api.getComponents(), media.getSchema(), visited));
		};
	}

	private static void addPatchAlternatives(OpenAPI api, String name, String nonBlankField, List<String> fields) {
		Schema<?> schema = api.getComponents().getSchemas().get(name);
		if (schema != null) {
			schema.getProperties().get(nonBlankField).setPattern(NON_BLANK);
			// anyOf cho phép gửi đồng thời nhiều trường, nhưng từ chối cả {} và body chỉ có trường không hỗ trợ.
			for (String field : fields) {
				schema.addAnyOfItem(new ObjectSchema().required(List.of(field)));
			}
		}
	}

	private static void normalizePropertySchemas(Schema<?> schema) {
		if (schema.getProperties() == null) {
			return;
		}
		for (Schema<?> property : schema.getProperties().values()) {
			// @Size(max = ...) có thể ghi đè minLength do @NotBlank thành 0 ở bước sinh schema.
			if (NON_BLANK.equals(property.getPattern()) && (property.getMinLength() == null || property.getMinLength() == 0)) {
				property.setMinLength(1);
			}
			includeNullEnumValue(property);
		}
	}

	private static <T> void includeNullEnumValue(Schema<T> schema) {
		if (schema.getTypes() != null && schema.getTypes().contains("null")
				&& schema.getEnum() != null && schema.getEnum().stream().noneMatch(Objects::isNull)) {
			List<T> values = new ArrayList<>(schema.getEnum());
			values.add(null);
			schema.setEnum(values);
		}
	}

	/** Trường trong DTO response luôn có mặt, kể cả khi giá trị là null (quy ước API mục 2). */
	private static void requireResponseProperties(Components components, Schema<?> schema, Set<String> visited) {
		if (schema == null) {
			return;
		}
		String ref = schema.get$ref();
		if (ref != null && ref.startsWith(SCHEMA_PREFIX) && visited.add(ref)) {
			requireResponseProperties(components, components.getSchemas().get(ref.substring(SCHEMA_PREFIX.length())),
					visited);
		}
		if (schema.getProperties() != null) {
			schema.setRequired(List.copyOf(schema.getProperties().keySet()));
			schema.getProperties().values().forEach(property -> requireResponseProperties(components, property, visited));
		}
		if ("date-time".equals(schema.getFormat()) && schema.getDescription() == null) {
			schema.setDescription("Thời điểm theo UTC (Z).");
		}
		requireResponseProperties(components, schema.getItems(), visited);
	}

	private static Schema<?> problemSchema(boolean validation) {
		Schema<?> code = new StringSchema();
		ObjectSchema schema = new ObjectSchema();
		schema.addProperty("type", new StringSchema().format("uri-reference").example("about:blank"));
		schema.addProperty("title", new StringSchema());
		schema.addProperty("status", new IntegerSchema());
		schema.addProperty("detail", new StringSchema());
		schema.addProperty("instance", new StringSchema().format("uri-reference"));
		schema.addProperty("code", code);
		schema.addProperty("timestamp", new StringSchema().format("date-time").description("Thời điểm theo UTC (Z)."));
		schema.required(List.of("type", "title", "status", "detail", "instance", "code", "timestamp"));
		if (validation) {
			code.setConst("VALIDATION_ERROR");
			schema.addProperty("errors", new ArraySchema().items(reference(FIELD_ERROR)));
			schema.addRequiredItem("errors");
		}
		else {
			code.setNot(new StringSchema()._const("VALIDATION_ERROR"));
			schema.setNot(new ObjectSchema().required(List.of("errors")));
		}
		return schema;
	}

	private static Schema<?> reference(String name) {
		return new Schema<>().$ref(SCHEMA_PREFIX + name);
	}

}
