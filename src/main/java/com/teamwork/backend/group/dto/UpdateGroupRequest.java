package com.teamwork.backend.group.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Dữ liệu sửa thông tin nhóm ({@code PATCH /api/groups/{groupId}}), theo mục 11 của {@code docs/api/groups.md}
 * (#15).
 * <p>
 * Trường không gửi thì giữ nguyên giá trị cũ, nên cần biết trường nào có mặt trong JSON:
 * {@link UpdateGroupRequestDeserializer} ghi lại điều này vào {@code nameProvided} và {@code descriptionProvided}.
 * Tên và mô tả được bỏ khoảng trắng ở hai đầu như khi tạo nhóm; mô tả rỗng hoặc chỉ có khoảng trắng nghĩa là xóa
 * mô tả ({@code null}).
 */
@JsonDeserialize(using = UpdateGroupRequestDeserializer.class)
@ValidUpdateGroupRequest
public record UpdateGroupRequest(

		@Schema(hidden = true) boolean nameProvided,

		@Size(max = 100, message = "Tên nhóm tối đa 100 ký tự")
		@Schema(minLength = 1, description = "Bỏ khoảng trắng hai đầu; nếu gửi phải là chuỗi có nội dung.")
		String name,

		@Schema(hidden = true) boolean descriptionProvided,

		@Size(max = 500, message = "Mô tả nhóm tối đa 500 ký tự")
		@Schema(types = { "string", "null" }, description = "Null hoặc chỉ có khoảng trắng sẽ xóa mô tả.")
		String description) {

	public UpdateGroupRequest {
		name = (name != null) ? name.strip() : null;
		description = (description != null && !description.isBlank()) ? description.strip() : null;
	}

	/** Có ít nhất một trong hai trường {@code name}, {@code description} được gửi trong JSON. */
	public boolean hasAnyField() {
		return this.nameProvided || this.descriptionProvided;
	}

}
