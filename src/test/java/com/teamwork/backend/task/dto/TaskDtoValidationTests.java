package com.teamwork.backend.task.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Stream;

import com.teamwork.backend.task.TaskStatus;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Kiểm tra ràng buộc tĩnh Bean Validation và đọc/ghi JSON nghiêm ngặt trên các DTO của phân hệ nhiệm vụ (#20).
 */
class TaskDtoValidationTests {

	private static ValidatorFactory validatorFactory;

	private static Validator validator;

	private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

	@BeforeAll
	static void openValidator() {
		validatorFactory = Validation.buildDefaultValidatorFactory();
		validator = validatorFactory.getValidator();
	}

	@AfterAll
	static void closeValidator() {
		if (validatorFactory != null) {
			validatorFactory.close();
		}
	}

	@Test
	void createTaskRequestNormalizesFieldsAndAccepts255CharTitleAfterTrim() {
		String exactMax = "  " + "a".repeat(255) + "  ";
		CreateTaskRequest request = new CreateTaskRequest(exactMax, "  Mô tả công việc  ", LocalDate.of(2026, 12, 1),
				2L);

		assertThat(request.title()).isEqualTo("a".repeat(255));
		assertThat(request.description()).isEqualTo("Mô tả công việc");
		assertThat(validator.validate(request)).isEmpty();

		CreateTaskRequest blankDescription = new CreateTaskRequest("Nhiệm vụ", "  \t  ", LocalDate.of(2026, 12, 1),
				2L);
		assertThat(blankDescription.description()).isNull();
		assertThat(validator.validate(blankDescription)).isEmpty();
	}

	@Test
	void createTaskRequestRejectsMissingOrTooLongFields() {
		CreateTaskRequest missingAll = new CreateTaskRequest("   ", null, null, null);
		Set<ConstraintViolation<CreateTaskRequest>> violations = validator.validate(missingAll);

		assertThat(violations).extracting(v -> v.getPropertyPath().toString())
			.containsExactlyInAnyOrder("title", "dueDate", "assigneeId");

		CreateTaskRequest overMaxTitle = new CreateTaskRequest("a".repeat(256), null, LocalDate.of(2026, 12, 1), 2L);
		Set<ConstraintViolation<CreateTaskRequest>> lengthViolations = validator.validate(overMaxTitle);
		assertThat(lengthViolations).singleElement().satisfies(v -> {
			assertThat(v.getPropertyPath().toString()).isEqualTo("title");
			assertThat(v.getMessage()).isEqualTo("Tên nhiệm vụ tối đa 255 ký tự");
		});
	}

	@ParameterizedTest
	@MethodSource("invalidCreateJsonPayloads")
	void createTaskRequestRejectsWrongTypesAndInvalidDates(String json) {
		assertThatThrownBy(() -> JSON_MAPPER.readValue(json, CreateTaskRequest.class))
			.isInstanceOf(JacksonException.class);
	}

	static Stream<String> invalidCreateJsonPayloads() {
		return Stream.of(
				"""
						{"title": 123, "dueDate": "2026-12-01", "assigneeId": 2}
						""",
				"""
						{"title": "Hợp lệ", "description": true, "dueDate": "2026-12-01", "assigneeId": 2}
						""",
				"""
						{"title": "Hợp lệ", "dueDate": "2026-12-01", "assigneeId": "2"}
						""",
				"""
						{"title": "Hợp lệ", "dueDate": "2026-12-01", "assigneeId": 2.5}
						""",
				"""
						{"title": "Hợp lệ", "dueDate": 20261201, "assigneeId": 2}
						""",
				"""
						{"title": "Hợp lệ", "dueDate": "2026/12/01", "assigneeId": 2}
						""",
				"""
						{"title": "Hợp lệ", "dueDate": "2026-12-1", "assigneeId": 2}
						""",
				"""
						{"title": "Hợp lệ", "dueDate": "2026-02-29", "assigneeId": 2}
						""",
				"""
						{"title": "Hợp lệ", "dueDate": "2026-02-30", "assigneeId": 2}
						""",
				"""
						{"title": "Hợp lệ", "dueDate": "", "assigneeId": 2}
						""");
	}

	@Test
	void updateTaskRequestTracksProvidedFieldsVsExplicitNulls() {
		UpdateTaskRequest empty = JSON_MAPPER.readValue("{}", UpdateTaskRequest.class);
		assertThat(empty.hasAnyField()).isFalse();
		assertThat(validator.validate(empty)).singleElement().satisfies(v -> {
			assertThat(v.getPropertyPath().toString()).isEmpty();
			assertThat(v.getMessage()).isEqualTo("Cần cung cấp ít nhất một trường để cập nhật");
		});

		UpdateTaskRequest unknownOnly = JSON_MAPPER.readValue("""
				{"status": "DONE", "assigneeId": 3}
				""", UpdateTaskRequest.class);
		assertThat(unknownOnly.hasAnyField()).isFalse();
		assertThat(validator.validate(unknownOnly)).hasSize(1);

		UpdateTaskRequest titleOnly = JSON_MAPPER.readValue("""
				{"title": "  Tiêu đề mới  "}
				""", UpdateTaskRequest.class);
		assertThat(titleOnly.titleProvided()).isTrue();
		assertThat(titleOnly.title()).isEqualTo("Tiêu đề mới");
		assertThat(titleOnly.descriptionProvided()).isFalse();
		assertThat(titleOnly.dueDateProvided()).isFalse();
		assertThat(validator.validate(titleOnly)).isEmpty();

		UpdateTaskRequest clearDescription = JSON_MAPPER.readValue("""
				{"description": null}
				""", UpdateTaskRequest.class);
		assertThat(clearDescription.descriptionProvided()).isTrue();
		assertThat(clearDescription.description()).isNull();
		assertThat(validator.validate(clearDescription)).isEmpty();

		UpdateTaskRequest nullTitleAndDueDate = JSON_MAPPER.readValue("""
				{"title": null, "dueDate": null}
				""", UpdateTaskRequest.class);
		assertThat(nullTitleAndDueDate.titleProvided()).isTrue();
		assertThat(nullTitleAndDueDate.dueDateProvided()).isTrue();
		assertThat(validator.validate(nullTitleAndDueDate)).extracting(v -> v.getPropertyPath().toString())
			.containsExactlyInAnyOrder("title", "dueDate");

		UpdateTaskRequest overMaxTitle = JSON_MAPPER.readValue("""
				{"title": "%s"}
				""".formatted("b".repeat(256)), UpdateTaskRequest.class);
		assertThat(validator.validate(overMaxTitle)).singleElement().satisfies(v -> {
			assertThat(v.getPropertyPath().toString()).isEqualTo("title");
			assertThat(v.getMessage()).isEqualTo("Tên nhiệm vụ tối đa 255 ký tự");
		});
	}

	@ParameterizedTest
	@MethodSource("invalidUpdateJsonPayloads")
	void updateTaskRequestRejectsNonObjectsWrongTypesAndInvalidDates(String json) {
		assertThatThrownBy(() -> JSON_MAPPER.readValue(json, UpdateTaskRequest.class))
			.isInstanceOf(JacksonException.class);
	}

	static Stream<String> invalidUpdateJsonPayloads() {
		return Stream.of("[]", "\"chuỗi\"", "123", """
				{"title": 123}
				""", """
				{"description": ["abc"]}
				""", """
				{"dueDate": "2026-04-31"}
				""", """
				{"dueDate": 20261201}
				""");
	}

	@Test
	void updateTaskStatusRequestAcceptsValidStatusesAndRejectsMissingOrInvalidValues() {
		for (TaskStatus expected : TaskStatus.values()) {
			UpdateTaskStatusRequest valid = JSON_MAPPER.readValue("""
					{"status": "%s"}
					""".formatted(expected.name()), UpdateTaskStatusRequest.class);
			assertThat(validator.validate(valid)).isEmpty();
			assertThat(valid.toTaskStatus()).isEqualTo(expected);
		}

		for (String missingJson : new String[] { "{}", "{\"status\": null}" }) {
			UpdateTaskStatusRequest missing = JSON_MAPPER.readValue(missingJson, UpdateTaskStatusRequest.class);
			assertThat(validator.validate(missing)).singleElement().satisfies(v -> {
				assertThat(v.getPropertyPath().toString()).isEqualTo("status");
				assertThat(v.getMessage()).isEqualTo("Trạng thái không được để trống");
			});
		}

		for (String invalidValue : new String[] { "", "   ", "INVALID", "done", " TODO " }) {
			UpdateTaskStatusRequest invalid = new UpdateTaskStatusRequest(invalidValue);
			assertThat(validator.validate(invalid)).singleElement().satisfies(v -> {
				assertThat(v.getPropertyPath().toString()).isEqualTo("status");
				assertThat(v.getMessage()).isEqualTo("Trạng thái phải là một trong các giá trị TODO, IN_PROGRESS, DONE");
			});
		}
	}

	@ParameterizedTest
	@MethodSource("invalidStatusJsonPayloads")
	void updateTaskStatusRequestRejectsMalformedOrNonStringJson(String json) {
		assertThatThrownBy(() -> JSON_MAPPER.readValue(json, UpdateTaskStatusRequest.class))
			.isInstanceOf(JacksonException.class);
	}

	static Stream<String> invalidStatusJsonPayloads() {
		return Stream.of("{", "[]", """
				{"status": 123}
				""", """
				{"status": true}
				""", """
				{"status": ["DONE"]}
				""", """
				{"status": {"value": "DONE"}}
				""");
	}

	@Test
	void taskDetailResponseSerializesAllTenFieldsIncludingNullDescription() {
		TaskDetailResponse response = new TaskDetailResponse(12L, 3L, "Thiết kế giao diện", null, TaskStatus.TODO,
				LocalDate.of(2026, 11, 30), new TaskUserSummaryResponse(2L, "Phạm Đức An"),
				new TaskUserSummaryResponse(1L, "Nguyễn Minh Tuấn"), Instant.parse("2026-11-26T08:00:00Z"),
				Instant.parse("2026-11-27T03:15:00Z"));

		String json = JSON_MAPPER.writeValueAsString(response);

		assertThat(json).contains("\"id\":12", "\"groupId\":3", "\"title\":\"Thiết kế giao diện\"",
				"\"description\":null", "\"status\":\"TODO\"", "\"dueDate\":\"2026-11-30\"",
				"\"assignee\":{\"id\":2,\"fullName\":\"Phạm Đức An\"}",
				"\"creator\":{\"id\":1,\"fullName\":\"Nguyễn Minh Tuấn\"}",
				"\"createdAt\":\"2026-11-26T08:00:00Z\"", "\"updatedAt\":\"2026-11-27T03:15:00Z\"");
	}

}
