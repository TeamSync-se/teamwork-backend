package com.teamwork.backend.message;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.message.dto.MessageResponse;
import com.teamwork.backend.message.dto.SendMessageRequest;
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

@RestController
@RequestMapping("/api/groups/{groupId}/messages")
public class MessageController {

	private final MessageService service;

	MessageController(MessageService service) {
		this.service = service;
	}

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	public MessageResponse send(@PathVariable Long groupId, @CurrentUserId Long userId,
			@Valid @RequestBody SendMessageRequest request) {
		return this.service.send(groupId, userId, request);
	}

	@GetMapping
	public PageResponse<MessageResponse> list(@PathVariable Long groupId, @CurrentUserId Long userId,
			@RequestParam(defaultValue = "0") @Min(value = 0, message = "Số trang không được nhỏ hơn 0") int page,
			@RequestParam(defaultValue = "20") @Min(value = 1, message = "Số tin nhắn mỗi trang phải từ 1 đến 100")
			@Max(value = 100, message = "Số tin nhắn mỗi trang phải từ 1 đến 100") int size,
			@RequestParam(required = false) String q) {
		return this.service.list(groupId, userId, page, size, q);
	}

}
