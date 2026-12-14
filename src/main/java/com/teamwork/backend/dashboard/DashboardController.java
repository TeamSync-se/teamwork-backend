package com.teamwork.backend.dashboard;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.dashboard.dto.DashboardResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * API Dashboard cá nhân tổng hợp và lọc theo nhóm (#32), theo {@code docs/api/dashboard.md}. Yêu cầu đăng nhập.
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

	private final DashboardService dashboardService;

	public DashboardController(DashboardService dashboardService) {
		this.dashboardService = dashboardService;
	}

	@GetMapping
	public DashboardResponse getDashboard(@CurrentUserId Long currentUserId,
			@RequestParam(name = "groupId", required = false) Long groupId) {
		return this.dashboardService.getDashboard(currentUserId, groupId);
	}

}
