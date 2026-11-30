package com.teamwork.backend.task.dto;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.CodePointLength;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Dữ liệu tạo nhiệm vụ mới ({@code POST /api/groups/{groupId}/tasks}), theo mục 3 của {@code docs/api/tasks.md}.
 * <p>
 * {@code title} và {@code description} được bỏ khoảng trắng ở hai đầu trước khi kiểm tra; {@code description} rỗng
 * hoặc chỉ có khoảng trắng được chuẩn hóa thành {@code null}.
 */
public record CreateTaskRequest(

		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		@NotBlank(message = "Tên nhiệm vụ không được để trống")
		@CodePointLength(max = 255, message = "Tên nhiệm vụ tối đa 255 ký tự")
		String title,

		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		String description,

		@JsonDeserialize(using = StrictJsonDeserializers.IsoLocalDateDeserializer.class)
		@NotNull(message = "Hạn chót không được để trống")
		LocalDate dueDate,

		@JsonDeserialize(using = StrictJsonDeserializers.StrictLongDeserializer.class)
		@NotNull(message = "Người phụ trách không được để trống")
		Long assigneeId) {

	public CreateTaskRequest {
		title = (title != null) ? title.strip() : null;
		description = (description != null && !description.isBlank()) ? description.strip() : null;
	}

}
