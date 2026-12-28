package com.teamwork.backend.dashboard.dto;

/**
 * Tổng hợp số lượng nhiệm vụ của toàn nhóm (bao gồm nhiệm vụ lịch sử của thành viên đã rời nhóm), phục vụ
 * {@code GET /api/groups/{groupId}/member-task-stats} (#41).
 */
public record TaskStatsSummaryResponse(
		long totalTasks,
		long todoCount,
		long inProgressCount,
		long doneCount,
		long overdueCount) {

}
