package com.teamwork.backend.meeting;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.meeting.dto.CheckMeetingConflictsRequest;
import com.teamwork.backend.meeting.dto.MeetingConflictCheckResponse;
import com.teamwork.backend.meeting.dto.MeetingConflictsResponse;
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
	public MeetingConflictCheckResponse checkPlannedConflicts(@PathVariable("groupId") Long groupId,
			@CurrentUserId Long currentUserId, @Valid @RequestBody CheckMeetingConflictsRequest request) {
		return this.meetingConflictService.checkPlannedConflicts(groupId, currentUserId, request);
	}

	/**
	 * Kiểm tra cảnh báo trùng lịch của một cuộc họp hiện có trong nhóm (UC15 bước 3 & 3a, #40).
	 */
	@GetMapping("/meetings/{meetingId}/conflicts")
	public MeetingConflictsResponse getMeetingConflicts(@PathVariable("groupId") Long groupId,
			@PathVariable("meetingId") Long meetingId, @CurrentUserId Long currentUserId) {
		return this.meetingConflictService.getMeetingConflicts(groupId, meetingId, currentUserId);
	}

}
