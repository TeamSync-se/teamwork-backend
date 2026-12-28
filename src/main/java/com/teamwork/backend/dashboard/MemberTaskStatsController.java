package com.teamwork.backend.dashboard;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.dashboard.dto.GroupMemberTaskStatsResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API thống kê tiến độ nhiệm vụ theo thành viên trong nhóm (#41), theo {@code docs/api/dashboard.md}.
 * Yêu cầu đăng nhập và là thành viên hiện tại của nhóm.
 */
@Tag(name = "Dashboard cá nhân")
@RestController
@RequestMapping("/api/groups/{groupId}/member-task-stats")
public class MemberTaskStatsController {

	private final MemberTaskStatsService memberTaskStatsService;

	public MemberTaskStatsController(MemberTaskStatsService memberTaskStatsService) {
		this.memberTaskStatsService = memberTaskStatsService;
	}

	@GetMapping
	@Operation(summary = "Xem thống kê tiến độ nhiệm vụ theo thành viên",
			description = "Trả tổng hợp số nhiệm vụ toàn nhóm (bao gồm nhiệm vụ lịch sử của thành viên đã rời nhóm) "
					+ "và thống kê cho từng thành viên hiện tại theo thứ tự danh sách thành viên nhóm (#14). "
					+ "Điều kiện trễ hạn so với ngày hiện tại múi giờ Asia/Ho_Chi_Minh.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — groupId không phải số nguyên.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	public GroupMemberTaskStatsResponse getMemberTaskStats(@CurrentUserId Long currentUserId,
			@PathVariable("groupId") Long groupId) {
		return this.memberTaskStatsService.getMemberTaskStats(groupId, currentUserId);
	}

}
