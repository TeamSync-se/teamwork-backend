package com.teamwork.backend.group.dto;

import com.teamwork.backend.group.GroupRole;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Vai trò mới của một thành viên, theo mục 12 của {@code docs/api/groups.md} (#15).
 * <p>
 * {@code role} nhận kiểu chuỗi rồi mới đổi sang {@link GroupRole}: nếu khai báo thẳng kiểu enum, giá trị lạ như
 * {@code "ADMIN"} làm hỏng bước đọc JSON và trả {@code BAD_REQUEST}, thay vì {@code VALIDATION_ERROR} kèm lỗi cho
 * trường {@code role} như hợp đồng quy định.
 */
public record ChangeMemberRoleRequest(

		@Schema(allowableValues = { "LEADER", "MEMBER" })
		@NotNull(message = "Vai trò không được để trống")
		@Pattern(regexp = "LEADER|MEMBER", message = "Vai trò phải là LEADER hoặc MEMBER")
		String role) {

	/** Gọi sau khi đã kiểm tra dữ liệu, khi {@code role} chắc chắn là một trong hai giá trị hợp lệ. */
	public GroupRole toGroupRole() {
		return GroupRole.valueOf(this.role);
	}

}
