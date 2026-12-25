package com.teamwork.backend.thread;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.thread.dto.SendThreadMessageRequest;
import com.teamwork.backend.thread.dto.ThreadMessageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Thảo luận")
@RestController
@RequestMapping("/api/groups/{groupId}/thread-messages")
public class ThreadMessageController {

	private final ThreadMessageService service;

	ThreadMessageController(ThreadMessageService service) {
		this.service = service;
	}

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Gửi phản hồi cho tài nguyên hoặc nhiệm vụ",
			description = "Nội dung là văn bản thuần, tối đa 2.000 ký tự sau khi bỏ khoảng trắng ở hai đầu.")
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu ID, JSON hoặc targetType sai; VALIDATION_ERROR nếu thiếu trường bắt buộc, targetId không"
					+ " dương hoặc nội dung không hợp lệ.")
	@ApiResponse(responseCode = "404",
			description = "NOT_FOUND — nhóm hoặc đối tượng không tồn tại, đối tượng thuộc nhóm khác hoặc người gọi không thuộc nhóm.")
	@ApiResponse(responseCode = "500", description = "INTERNAL_ERROR — lỗi không lường trước ở backend.")
	@ApiResponse(responseCode = "500", description = "INTERNAL_ERROR — lỗi không lường trước ở backend.")
	public ThreadMessageResponse send(@PathVariable Long groupId, @CurrentUserId Long userId,
			@Valid @RequestBody SendThreadMessageRequest request) {
		return this.service.send(groupId, userId, request);
	}

	@GetMapping
	@Operation(summary = "Đọc phản hồi cho tài nguyên hoặc nhiệm vụ",
			description = "Đọc theo targetType và targetId, phân trang từ 0.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu nhóm, đối tượng hoặc bộ lọc sai kiểu/thiếu; VALIDATION_ERROR nếu targetId không dương hoặc"
					+ " page/size ngoài khoảng.")
	@ApiResponse(responseCode = "404",
			description = "NOT_FOUND — nhóm hoặc đối tượng không tồn tại, đối tượng thuộc nhóm khác hoặc người gọi không thuộc nhóm.")
	public PageResponse<ThreadMessageResponse> list(@PathVariable Long groupId, @CurrentUserId Long userId,
			@RequestParam ThreadTargetType targetType,
			@RequestParam @Positive(message = "Mã đối tượng phải lớn hơn 0") Long targetId,
			@RequestParam(defaultValue = "0") @Min(value = 0, message = "Số trang không được nhỏ hơn 0") int page,
			@RequestParam(defaultValue = "20") @Min(value = 1, message = "Số phản hồi mỗi trang phải từ 1 đến 100")
			@Max(value = 100, message = "Số phản hồi mỗi trang phải từ 1 đến 100") int size) {
		return this.service.list(groupId, userId, targetType, targetId, page, size);
	}

}
