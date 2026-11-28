package com.teamwork.backend.group;

/**
 * Vai trò của một người trong một nhóm (QĐ03). Lưu ở cột {@code group_members.role} và trả cho frontend đúng
 * tên hằng ({@code "LEADER"}, {@code "MEMBER"}); đổi tên là đổi hợp đồng {@code docs/api/groups.md}.
 */
public enum GroupRole {

	/** Trưởng nhóm: người tạo nhóm hoặc được cấp quyền quản trị nhóm. */
	LEADER,

	/** Thành viên thường. */
	MEMBER

}
