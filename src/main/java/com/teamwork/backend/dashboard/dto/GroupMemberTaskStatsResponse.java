package com.teamwork.backend.dashboard.dto;

import java.util.List;

/**
 * Kết quả thống kê tiến độ nhiệm vụ theo thành viên của một nhóm cho
 * {@code GET /api/groups/{groupId}/member-task-stats} (#41), theo {@code docs/api/dashboard.md}.
 */
public record GroupMemberTaskStatsResponse(
		Long groupId,
		TaskStatsSummaryResponse summary,
		List<MemberTaskStatsResponse> members) {

}
