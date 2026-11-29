package com.teamwork.backend.group;

/**
 * Vai trò của một người trong một nhóm (QĐ03). Lưu ở cột {@code group_members.role} và trả cho frontend đúng
 * tên hằng ({@code "LEADER"}, {@code "MEMBER"}); đổi tên là đổi hợp đồng {@code docs/api/groups.md}.
 */
public enum GroupRole {

	/** Trưởng nhóm: người tạo nhóm hoặc được cấp quyền quản trị nhóm. */
	LEADER,

	/** Thành viên thường. */
	MEMBER;

	/**
	 * Vai trò này có đủ quyền của {@code minimumRole} hay không. Trưởng nhóm có mọi quyền của thành viên thường, nên
	 * {@code LEADER} đạt mọi mức; {@code MEMBER} chỉ đạt mức {@code MEMBER}.
	 */
	public boolean isAtLeast(GroupRole minimumRole) {
		return this == LEADER || this == minimumRole;
	}

}
