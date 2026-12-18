package com.teamwork.backend.thread;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.thread.dto.SendThreadMessageRequest;
import com.teamwork.backend.thread.dto.ThreadMessageResponse;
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

@RestController
@RequestMapping("/api/groups/{groupId}/thread-messages")
public class ThreadMessageController {

	private final ThreadMessageService service;

	ThreadMessageController(ThreadMessageService service) {
		this.service = service;
	}

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	public ThreadMessageResponse send(@PathVariable Long groupId, @CurrentUserId Long userId,
			@Valid @RequestBody SendThreadMessageRequest request) {
		return this.service.send(groupId, userId, request);
	}

	@GetMapping
	public PageResponse<ThreadMessageResponse> list(@PathVariable Long groupId, @CurrentUserId Long userId,
			@RequestParam ThreadTargetType targetType,
			@RequestParam @Positive(message = "Mã đối tượng phải lớn hơn 0") Long targetId,
			@RequestParam(defaultValue = "0") @Min(value = 0, message = "Số trang không được nhỏ hơn 0") int page,
			@RequestParam(defaultValue = "20") @Min(value = 1, message = "Số phản hồi mỗi trang phải từ 1 đến 100")
			@Max(value = 100, message = "Số phản hồi mỗi trang phải từ 1 đến 100") int size) {
		return this.service.list(groupId, userId, targetType, targetId, page, size);
	}

}
