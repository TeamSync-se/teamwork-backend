package com.teamwork.backend.group.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Dữ liệu tạo nhóm, theo mục 2 của {@code docs/api/groups.md}.
 * <p>
 * Tên và mô tả được bỏ khoảng trắng ở hai đầu trước khi kiểm tra; mô tả rỗng hoặc chỉ có khoảng trắng được coi là
 * không có mô tả ({@code null}).
 */
public record CreateGroupRequest(

		@Schema(description = "Bỏ khoảng trắng hai đầu; tên không được trống.")
		@NotBlank(message = "Tên nhóm không được để trống")
		@Size(max = 100, message = "Tên nhóm tối đa 100 ký tự")
		String name,

		@Schema(types = { "string", "null" }, description = "Bỏ khoảng trắng hai đầu; trống thì lưu null.")
		@Size(max = 500, message = "Mô tả nhóm tối đa 500 ký tự")
		String description) {

	public CreateGroupRequest {
		name = (name != null) ? name.strip() : null;
		description = (description != null && !description.isBlank()) ? description.strip() : null;
	}

}
