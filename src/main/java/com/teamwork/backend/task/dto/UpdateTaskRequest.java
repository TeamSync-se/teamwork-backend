package com.teamwork.backend.task.dto;

import java.time.LocalDate;

import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Dữ liệu cập nhật từng phần thông tin nhiệm vụ ({@code PATCH /api/groups/{groupId}/tasks/{taskId}}), theo mục 6
 * của {@code docs/api/tasks.md}.
 */
@JsonDeserialize(using = UpdateTaskRequestDeserializer.class)
@ValidUpdateTaskRequest
public record UpdateTaskRequest(
		boolean titleProvided,
		String title,
		boolean descriptionProvided,
		String description,
		boolean dueDateProvided,
		LocalDate dueDate) {

	public UpdateTaskRequest {
		title = (title != null) ? title.strip() : null;
		description = (description != null && !description.isBlank()) ? description.strip() : null;
	}

	/** Có ít nhất một trong ba trường {@code title}, {@code description}, {@code dueDate} được gửi trong JSON. */
	public boolean hasAnyField() {
		return this.titleProvided || this.descriptionProvided || this.dueDateProvided;
	}

}
