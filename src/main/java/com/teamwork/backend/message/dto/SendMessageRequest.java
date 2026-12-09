package com.teamwork.backend.message.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SendMessageRequest(
		@NotBlank(message = "Tin nhắn không được để trống")
		@Size(max = 2000, message = "Tin nhắn không được dài quá 2000 ký tự")
		String content) {

	public SendMessageRequest {
		content = content == null ? null : content.strip();
	}

}
