package com.teamwork.backend.task.dto;

import com.teamwork.backend.common.json.StrictJsonDeserializers;
import com.teamwork.backend.task.TaskStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Trạng thái mới của nhiệm vụ theo mục 8 của {@code docs/api/tasks.md} (#22).
 * <p>
 * {@code status} nhận kiểu chuỗi chặt rồi mới đổi sang {@link TaskStatus}: giá trị không phải chuỗi JSON trả
 * {@code 400 BAD_REQUEST}, còn giá trị thiếu, {@code null}, rỗng hoặc ngoài danh sách hợp lệ trả
 * {@code 400 VALIDATION_ERROR} kèm lỗi cho trường {@code status}.
 */
public record UpdateTaskStatusRequest(
		@JsonDeserialize(using = StrictJsonDeserializers.StrictStringDeserializer.class)
		@Schema(allowableValues = { "TODO", "IN_PROGRESS", "DONE" })
		@NotNull(message = "Trạng thái không được để trống")
		@Pattern(regexp = "TODO|IN_PROGRESS|DONE",
				message = "Trạng thái phải là một trong các giá trị TODO, IN_PROGRESS, DONE")
		String status) {

	/** Gọi sau khi đã kiểm tra dữ liệu, khi {@code status} chắc chắn là một trong ba giá trị hợp lệ. */
	public TaskStatus toTaskStatus() {
		return TaskStatus.valueOf(this.status);
	}

}
