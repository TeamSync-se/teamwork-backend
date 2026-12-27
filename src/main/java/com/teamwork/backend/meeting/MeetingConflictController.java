package com.teamwork.backend.meeting;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.meeting.dto.CheckMeetingConflictsRequest;
import com.teamwork.backend.meeting.dto.MeetingConflictCheckResponse;
import com.teamwork.backend.meeting.dto.MeetingConflictsResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * API kiểm tra cảnh báo trùng lịch họp trong cùng nhóm (#40), theo mục 9 và 10 của {@code docs/api/meetings.md}.
 * Mọi endpoint đều yêu cầu đăng nhập và chỉ đọc dữ liệu để cảnh báo mềm.
 */
@Tag(name = "Cuộc họp")
@RestController
@RequestMapping("/api/groups/{groupId}")
public class MeetingConflictController {

	private final MeetingConflictService meetingConflictService;

	public MeetingConflictController(MeetingConflictService meetingConflictService) {
		this.meetingConflictService = meetingConflictService;
	}

	/**
	 * Kiểm tra cảnh báo trùng lịch cho các khung giờ dự kiến trước khi tạo cuộc họp (UC13 kịch bản phụ 4a, #40).
	 */
	@PostMapping("/meeting-conflict-checks")
	@Operation(summary = "Kiểm tra cảnh báo trùng lịch trước khi tạo cuộc họp",
			description = "Chỉ đọc để cảnh báo mềm, không chặn tạo cuộc họp. Người gọi được tự động bổ sung vào danh sách kiểm tra. "
					+ "Áp dụng cùng quy tắc hợp lệ khung giờ với tạo cuộc họp (1 đến 20 khung giờ trong tương lai, "
					+ "không trùng cả thời điểm bắt đầu và kết thúc sau khi chuẩn hóa UTC đến microgiây, giao nhau một phần vẫn hợp lệ). "
					+ "Chỉ đối chiếu với các cuộc họp CONFIRMED chưa kết thúc trong cùng nhóm; chạm biên không tính trùng.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu JSON, thời điểm hoặc ID sai kiểu; VALIDATION_ERROR nếu vi phạm giới hạn trường;"
					+ " INVALID_TIME_SLOT nếu khung giờ không hợp lệ; INVALID_PARTICIPANT nếu người được mời không thuộc nhóm.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	public MeetingConflictCheckResponse checkPlannedConflicts(@PathVariable("groupId") Long groupId,
			@CurrentUserId Long currentUserId, @Valid @RequestBody CheckMeetingConflictsRequest request) {
		return this.meetingConflictService.checkPlannedConflicts(groupId, currentUserId, request);
	}

	/**
	 * Kiểm tra cảnh báo trùng lịch của một cuộc họp hiện có trong nhóm (UC15 bước 3 & 3a, #40).
	 */
	@GetMapping("/meetings/{meetingId}/conflicts")
	@Operation(summary = "Kiểm tra cảnh báo trùng lịch của cuộc họp hiện có",
			description = "Chỉ đọc để cảnh báo mềm cho các thành viên hiện còn thuộc nhóm trong danh sách tham dự, "
					+ "luôn loại trừ chính cuộc họp đang xét và chỉ đối chiếu với các cuộc họp CONFIRMED chưa kết thúc trong cùng nhóm. "
					+ "Cuộc họp VOTING trả toàn bộ khung giờ đề xuất; cuộc họp CONFIRMED chỉ trả khung giờ đã chốt.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — groupId hoặc meetingId không phải số nguyên.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — không tìm thấy nhóm/cuộc họp hoặc người gọi không thuộc nhóm.")
	public MeetingConflictsResponse getMeetingConflicts(@PathVariable("groupId") Long groupId,
			@PathVariable("meetingId") Long meetingId, @CurrentUserId Long currentUserId) {
		return this.meetingConflictService.getMeetingConflicts(groupId, meetingId, currentUserId);
	}

}
