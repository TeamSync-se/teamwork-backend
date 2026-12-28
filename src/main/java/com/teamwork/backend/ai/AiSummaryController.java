package com.teamwork.backend.ai;

import com.teamwork.backend.ai.dto.AiSummaryRequest;
import com.teamwork.backend.ai.dto.AiSummaryResponse;
import com.teamwork.backend.auth.CurrentUserId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** API AI tóm tắt trao đổi của nhóm (#25), hợp đồng ở {@code docs/api/ai.md}. */
@Tag(name = "Tóm tắt AI")
@RestController
@RequestMapping("/api/groups/{groupId}/ai/summaries")
public class AiSummaryController {

	private final AiSummaryService service;

	AiSummaryController(AiSummaryService service) {
		this.service = service;
	}

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "Tóm tắt trao đổi trong nhóm",
			description = "Chọn trò chuyện nhóm hoặc một luồng thảo luận. GROUP_CHAT không nhận đối tượng đích; THREAD cần targetType và targetId. Nếu có cả hai mốc, from phải trước hoặc bằng to.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu sai cú pháp hoặc kiểu; VALIDATION_ERROR nếu phạm vi sai; INSUFFICIENT_CONTENT nếu dưới 2"
					+ " tin hoặc tổng nội dung dưới 50 ký tự.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — không tìm thấy nhóm/đối tượng hoặc người gọi không thuộc nhóm.")
	@ApiResponse(responseCode = "502", description = "EXTERNAL_SERVICE_ERROR — AI trả lỗi hoặc nội dung không sử dụng được.")
	@ApiResponse(responseCode = "503", description = "EXTERNAL_SERVICE_ERROR — AI quá thời gian chờ hoặc không kết nối được.")
	@ApiResponse(responseCode = "500", description = "INTERNAL_ERROR — lỗi không lường trước ở backend.")
	public AiSummaryResponse summarize(@PathVariable Long groupId, @CurrentUserId Long userId,
			@Valid @RequestBody AiSummaryRequest request) {
		return this.service.summarize(groupId, userId, request);
	}

}
