package com.teamwork.backend.dashboard.dto;

import java.util.List;

/**
 * Dữ liệu tổng hợp Dashboard cá nhân cho {@code GET /api/dashboard} (#32), theo {@code docs/api/dashboard.md}.
 */
public record DashboardResponse(
		Long selectedGroupId,
		List<DashboardGroupSummaryResponse> groups,
		List<DashboardTaskResponse> assignedTasks,
		List<DashboardTaskResponse> upcomingDeadlines,
		List<DashboardMeetingResponse> upcomingMeetings) {

}
