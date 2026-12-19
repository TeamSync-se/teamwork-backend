package com.teamwork.backend.dashboard.dto;

import com.teamwork.backend.common.page.PageResponse;

/**
 * Dữ liệu tổng hợp Dashboard cá nhân cho {@code GET /api/dashboard} (#32), theo {@code docs/api/dashboard.md}.
 */
public record DashboardResponse(
		PageResponse<DashboardTaskResponse> tasks,
		DashboardSectionResponse<DashboardTaskResponse> upcomingDeadlines,
		DashboardSectionResponse<DashboardMeetingResponse> upcomingMeetings) {

}
