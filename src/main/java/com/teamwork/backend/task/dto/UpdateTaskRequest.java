package com.teamwork.backend.task.dto;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Dữ liệu cập nhật từng phần thông tin nhiệm vụ ({@code PATCH /api/groups/{groupId}/tasks/{taskId}}), theo mục 6
 * của {@code docs/api/tasks.md}.
 */
@JsonDeserialize(using = UpdateTaskRequestDeserializer.class)
@ValidUpdateTaskRequest
public record UpdateTaskRequest(
		@Schema(hidden = true) boolean titleProvided,
		@Schema(minLength = 1, maxLength = 255, description = "Bỏ khoảng trắng hai đầu; nếu gửi phải là chuỗi có nội dung.")
		String title,
		@Schema(hidden = true) boolean descriptionProvided,
		@Schema(types = { "string", "null" }, description = "Null hoặc chỉ có khoảng trắng sẽ xóa mô tả.")
		String description,
		@Schema(hidden = true) boolean dueDateProvided,
		@Schema(format = "date", description = "Nếu gửi, ngày phải từ hôm nay theo giờ Việt Nam trở đi.")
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
