package com.teamwork.backend.thread.dto;

import com.teamwork.backend.thread.ThreadTargetType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record SendThreadMessageRequest(
		@NotNull(message = "Loại đối tượng không được để trống")
		ThreadTargetType targetType,
		@NotNull(message = "Mã đối tượng không được để trống")
		@Positive(message = "Mã đối tượng phải lớn hơn 0")
		Long targetId,
		@NotBlank(message = "Phản hồi không được để trống")
		@Size(max = 2000, message = "Phản hồi không được dài quá 2000 ký tự")
		String content) {

	public SendThreadMessageRequest {
		content = content == null ? null : content.strip();
	}

}
