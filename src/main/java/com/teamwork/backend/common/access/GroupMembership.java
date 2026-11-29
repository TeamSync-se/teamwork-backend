package com.teamwork.backend.common.access;

import com.teamwork.backend.group.GroupRole;

/**
 * Tư cách thành viên của một người trong một nhóm, do {@link GroupAccessService} trả về sau khi đã kiểm tra trong
 * CSDL. {@code role} là vai trò hiện tại của người đó, không phải vai trò frontend gửi lên.
 */
public record GroupMembership(Long groupId, Long userId, GroupRole role) {

	/**
	 * Người này là Trưởng nhóm. Dùng cho các quyền dạng "người tạo hoặc Trưởng nhóm", "người phụ trách hoặc Trưởng
	 * nhóm"; quyền chỉ dành cho Trưởng nhóm thì dùng {@link GroupAccessService#requireRole}.
	 */
	public boolean isLeader() {
		return this.role == GroupRole.LEADER;
	}

}
