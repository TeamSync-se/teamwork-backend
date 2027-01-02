package com.teamwork.backend.task.dto;

import java.time.LocalDate;

import com.teamwork.backend.common.json.StrictJsonDeserializers;
import io.swagger.v3.oas.annotations.media.Schema;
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
		@Schema(maxLength = 255, description = "Bỏ khoảng trắng hai đầu; tên không được trống.")
		@NotBlank(message = "Tên nhiệm vụ không được để trống")
		@CodePointLength(max = 255, message = "Tên nhiệm vụ tối đa 255 ký tự")
		String title,

		@Schema(types = { "string", "null" }, description = "Bỏ khoảng trắng hai đầu; trống thì lưu null.")
		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		String description,

		@JsonDeserialize(using = StrictJsonDeserializers.IsoLocalDateDeserializer.class)
		@Schema(format = "date", description = "Từ hôm nay theo giờ Việt Nam trở đi.")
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
