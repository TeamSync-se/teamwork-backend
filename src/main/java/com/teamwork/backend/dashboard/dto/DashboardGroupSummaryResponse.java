package com.teamwork.backend.dashboard.dto;

import com.teamwork.backend.group.GroupRole;

/**
 * Thông tin tóm tắt một nhóm mà người gọi đang tham gia để hiển thị và lọc trên Dashboard (#32).
 */
public record DashboardGroupSummaryResponse(
		Long id,
		String name,
		GroupRole myRole) {

}
