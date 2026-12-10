package com.teamwork.backend.meeting;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.meeting.dto.ConfirmMeetingRequest;
import com.teamwork.backend.meeting.dto.CreateMeetingRequest;
import com.teamwork.backend.meeting.dto.MeetingDetailResponse;
import com.teamwork.backend.meeting.dto.MeetingVotesSummaryResponse;
import com.teamwork.backend.meeting.dto.SubmitVotesRequest;
import com.teamwork.backend.meeting.dto.SubmitVotesResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API của phân hệ cuộc họp, theo {@code docs/api/meetings.md}. Mọi endpoint đều yêu cầu đăng nhập.
 */
@RestController
@RequestMapping("/api/groups/{groupId}/meetings")
public class MeetingController {

	private final MeetingService meetingService;

	public MeetingController(MeetingService meetingService) {
		this.meetingService = meetingService;
	}

	/**
	 * Tạo cuộc họp mới và đề xuất khung giờ cho nhóm (UC13, #27).
	 */
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public MeetingDetailResponse createMeeting(@PathVariable("groupId") Long groupId, @CurrentUserId Long currentUserId,
			@Valid @RequestBody CreateMeetingRequest request) {
		return this.meetingService.createMeeting(groupId, currentUserId, request);
	}

	/**
	 * Ghi nhận, cập nhật hoặc hủy bình chọn khung giờ họp của người gọi (UC14, #28).
	 */
	@PostMapping("/{meetingId}/votes")
	public SubmitVotesResponse submitVotes(@PathVariable("groupId") Long groupId,
			@PathVariable("meetingId") Long meetingId, @CurrentUserId Long currentUserId,
			@Valid @RequestBody SubmitVotesRequest request) {
		return this.meetingService.submitVotes(groupId, meetingId, currentUserId, request);
	}

	/**
	 * Tổng hợp bình chọn và gợi ý khung giờ phù hợp nhất cho cuộc họp (UC14, #29).
	 */
	@GetMapping("/{meetingId}/votes")
	public MeetingVotesSummaryResponse getVoteSummary(@PathVariable("groupId") Long groupId,
			@PathVariable("meetingId") Long meetingId, @CurrentUserId Long currentUserId) {
		return this.meetingService.getVoteSummary(groupId, meetingId, currentUserId);
	}

	/**
	 * Chốt lịch họp chính thức và cập nhật liên kết họp bên ngoài (UC15, #30).
	 */
	@PostMapping("/{meetingId}/confirm")
	public MeetingDetailResponse confirmMeeting(@PathVariable("groupId") Long groupId,
			@PathVariable("meetingId") Long meetingId, @CurrentUserId Long currentUserId,
			@Valid @RequestBody ConfirmMeetingRequest request) {
		return this.meetingService.confirmMeeting(groupId, meetingId, currentUserId, request);
	}

}
