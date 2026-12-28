package com.teamwork.backend.dashboard.dto;

import com.teamwork.backend.group.GroupRole;

/**
 * Số liệu thống kê nhiệm vụ của một thành viên hiện tại trong nhóm, phục vụ
 * {@code GET /api/groups/{groupId}/member-task-stats} (#41).
 */
public record MemberTaskStatsResponse(
		Long userId,
		String fullName,
		GroupRole role,
		long totalTasks,
		long todoCount,
		long inProgressCount,
		long doneCount,
		long overdueCount) {

}
