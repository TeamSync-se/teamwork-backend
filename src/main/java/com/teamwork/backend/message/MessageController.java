package com.teamwork.backend.message;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.message.dto.MessageResponse;
import com.teamwork.backend.message.dto.SendMessageRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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

@Tag(name = "Tin nhắn")
@RestController
@RequestMapping("/api/groups/{groupId}/messages")
public class MessageController {

	private final MessageService service;

	MessageController(MessageService service) {
		this.service = service;
	}

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Gửi tin nhắn vào nhóm",
			description = "Tin nhắn là văn bản thuần, tối đa 2.000 ký tự sau khi bỏ khoảng trắng ở hai đầu.")
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu groupId hoặc JSON sai; VALIDATION_ERROR nếu nội dung trống hoặc quá dài.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	@ApiResponse(responseCode = "500", description = "INTERNAL_ERROR — lỗi không lường trước ở backend.")
	public MessageResponse send(@PathVariable Long groupId, @CurrentUserId Long userId,
			@Valid @RequestBody SendMessageRequest request) {
		return this.service.send(groupId, userId, request);
	}

	@GetMapping
	@Operation(summary = "Đọc lịch sử tin nhắn",
			description = "Tin nhắn được trả từ mới đến cũ; trang đếm từ 0.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu ID hoặc tham số phân trang sai kiểu; VALIDATION_ERROR nếu page hoặc size ngoài khoảng.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	@ApiResponse(responseCode = "500", description = "INTERNAL_ERROR — lỗi không lường trước ở backend.")
	public PageResponse<MessageResponse> list(@PathVariable Long groupId, @CurrentUserId Long userId,
			@RequestParam(defaultValue = "0") @Min(value = 0, message = "Số trang không được nhỏ hơn 0") int page,
			@RequestParam(defaultValue = "20") @Min(value = 1, message = "Số tin nhắn mỗi trang phải từ 1 đến 100")
			@Max(value = 100, message = "Số tin nhắn mỗi trang phải từ 1 đến 100") int size,
			@RequestParam(required = false) String q) {
		return this.service.list(groupId, userId, page, size, q);
	}

}
