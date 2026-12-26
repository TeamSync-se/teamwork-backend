package com.teamwork.backend.meeting;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.meeting.dto.ConfirmMeetingRequest;
import com.teamwork.backend.meeting.dto.CreateMeetingRequest;
import com.teamwork.backend.meeting.dto.MeetingDetailResponse;
import com.teamwork.backend.meeting.dto.MeetingSummaryResponse;
import com.teamwork.backend.meeting.dto.MeetingVotesSummaryResponse;
import com.teamwork.backend.meeting.dto.SubmitVotesRequest;
import com.teamwork.backend.meeting.dto.SubmitVotesResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API của phân hệ cuộc họp, theo {@code docs/api/meetings.md}. Mọi endpoint đều yêu cầu đăng nhập.
 */
@Tag(name = "Cuộc họp")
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
	@Operation(summary = "Tạo cuộc họp và đề xuất khung giờ",
			description = "Người tạo tự động tham dự. Mỗi khung giờ phải bắt đầu trong tương lai và kết thúc sau lúc bắt đầu. "
					+ "Hai khung trùng cả thời điểm bắt đầu và kết thúc sau khi chuẩn hóa UTC đến microgiây bị từ chối. "
					+ "Các khung giờ giao nhau một phần vẫn hợp lệ.")
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu JSON hoặc ID sai kiểu; VALIDATION_ERROR nếu vi phạm giới hạn trường; INVALID_TIME_SLOT nếu"
					+ " giờ sai; INVALID_PARTICIPANT nếu người tham dự không thuộc nhóm.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	public MeetingDetailResponse createMeeting(@PathVariable("groupId") Long groupId, @CurrentUserId Long currentUserId,
			@Valid @RequestBody CreateMeetingRequest request) {
		return this.meetingService.createMeeting(groupId, currentUserId, request);
	}

	/**
	 * Xem danh sách cuộc họp của nhóm có phân trang và lọc theo trạng thái/thời điểm (UC15, FR-22, #31).
	 */
	@GetMapping
	@Operation(summary = "Xem danh sách cuộc họp",
			description = "Có thể lọc theo trạng thái hoặc thời điểm bằng status.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu status hoặc kiểu tham số sai; VALIDATION_ERROR nếu page/size ngoài khoảng.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	public PageResponse<MeetingSummaryResponse> listMeetings(@PathVariable("groupId") Long groupId,
			@CurrentUserId Long currentUserId,
			@RequestParam(name = "status", required = false) MeetingStatusFilter status,
			@RequestParam(name = "page", defaultValue = "0") @Min(value = 0, message = "Số trang không được nhỏ hơn 0") int page,
			@RequestParam(name = "size", defaultValue = "20") @Min(value = 1, message = "Số cuộc họp mỗi trang phải từ 1 đến 100")
			@Max(value = 100, message = "Số cuộc họp mỗi trang phải từ 1 đến 100") int size) {
		return this.meetingService.listMeetings(groupId, currentUserId, status, page, size);
	}

	/**
	 * Xem chi tiết một cuộc họp của nhóm (UC15, FR-22, #31).
	 */
	@GetMapping("/{meetingId}")
	@Operation(summary = "Xem chi tiết cuộc họp")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — groupId hoặc meetingId không phải số nguyên.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — không tìm thấy nhóm/cuộc họp hoặc người gọi không thuộc nhóm.")
	public MeetingDetailResponse getMeetingDetail(@PathVariable("groupId") Long groupId,
			@PathVariable("meetingId") Long meetingId, @CurrentUserId Long currentUserId) {
		return this.meetingService.getMeetingDetail(groupId, meetingId, currentUserId);
	}

	/**
	 * Ghi nhận, cập nhật hoặc hủy bình chọn khung giờ họp của người gọi (UC14, #28).
	 */
	@PostMapping("/{meetingId}/votes")
	@Operation(summary = "Gửi, thay thế hoặc hủy bình chọn khung giờ",
			description = "Gửi danh sách rỗng để hủy toàn bộ phiếu của mình. Các ID phải thuộc chính cuộc họp.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu JSON hoặc ID sai kiểu; VALIDATION_ERROR nếu thiếu danh sách hoặc có phần tử null;"
					+ " INVALID_SLOT_SELECTION nếu chọn khung giờ không thuộc cuộc họp.")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN — người gọi không nằm trong danh sách tham dự.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — không tìm thấy nhóm/cuộc họp hoặc người gọi không thuộc nhóm.")
	@ApiResponse(responseCode = "409", description = "MEETING_ALREADY_CONFIRMED — lịch họp đã được chốt.")
	public SubmitVotesResponse submitVotes(@PathVariable("groupId") Long groupId,
			@PathVariable("meetingId") Long meetingId, @CurrentUserId Long currentUserId,
			@Valid @RequestBody SubmitVotesRequest request) {
		return this.meetingService.submitVotes(groupId, meetingId, currentUserId, request);
	}

	/**
	 * Tổng hợp bình chọn và gợi ý khung giờ phù hợp nhất cho cuộc họp (UC14, #29).
	 */
	@GetMapping("/{meetingId}/votes")
	@Operation(summary = "Xem tổng hợp phiếu và gợi ý khung giờ")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — groupId hoặc meetingId không phải số nguyên.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — không tìm thấy nhóm/cuộc họp hoặc người gọi không thuộc nhóm.")
	public MeetingVotesSummaryResponse getVoteSummary(@PathVariable("groupId") Long groupId,
			@PathVariable("meetingId") Long meetingId, @CurrentUserId Long currentUserId) {
		return this.meetingService.getVoteSummary(groupId, meetingId, currentUserId);
	}

	/**
	 * Chốt lịch họp chính thức và cập nhật liên kết họp bên ngoài (UC15, #30).
	 */
	@PostMapping("/{meetingId}/confirm")
	@Operation(summary = "Chốt lịch họp chính thức",
			description = "Người tạo hoặc Trưởng nhóm chọn một khung giờ của cuộc họp chưa kết thúc.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu JSON hoặc ID sai kiểu; VALIDATION_ERROR nếu thiếu khung giờ hoặc link sai;"
					+ " INVALID_SLOT_SELECTION nếu chọn sai khung; INVALID_TIME_SLOT nếu khung giờ đã kết thúc.")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN — người gọi không phải người tạo hay Trưởng nhóm.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — không tìm thấy nhóm/cuộc họp hoặc người gọi không thuộc nhóm.")
	@ApiResponse(responseCode = "409", description = "MEETING_ALREADY_CONFIRMED — lịch họp đã được chốt.")
	public MeetingDetailResponse confirmMeeting(@PathVariable("groupId") Long groupId,
			@PathVariable("meetingId") Long meetingId, @CurrentUserId Long currentUserId,
			@Valid @RequestBody ConfirmMeetingRequest request) {
		return this.meetingService.confirmMeeting(groupId, meetingId, currentUserId, request);
	}

}
