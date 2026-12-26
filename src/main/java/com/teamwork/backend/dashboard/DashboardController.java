package com.teamwork.backend.dashboard;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.dashboard.dto.DashboardResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * API Dashboard cá nhân tổng hợp và lọc theo nhóm (#32), theo {@code docs/api/dashboard.md}. Yêu cầu đăng nhập.
 */
@Tag(name = "Dashboard cá nhân")
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

	private final DashboardService dashboardService;

	public DashboardController(DashboardService dashboardService) {
		this.dashboardService = dashboardService;
	}

	@GetMapping
	@Operation(summary = "Xem tổng quan cá nhân",
			description = "Bỏ qua groupId để tổng hợp các nhóm hiện tại. Chỉ danh sách tasks áp dụng page và size.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu groupId/page/size sai kiểu; VALIDATION_ERROR nếu page/size ngoài khoảng.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm lọc không tồn tại hoặc người gọi không thuộc nhóm.")
	public DashboardResponse getDashboard(@CurrentUserId Long currentUserId,
			@RequestParam(name = "groupId", required = false) Long groupId,
			@RequestParam(name = "page", defaultValue = "0") @Min(value = 0, message = "Số trang không được nhỏ hơn 0") int page,
			@RequestParam(name = "size", defaultValue = "20") @Min(value = 1, message = "Số nhiệm vụ mỗi trang phải từ 1 đến 100")
			@Max(value = 100, message = "Số nhiệm vụ mỗi trang phải từ 1 đến 100") int size) {
		return this.dashboardService.getDashboard(currentUserId, groupId, page, size);
	}

}
