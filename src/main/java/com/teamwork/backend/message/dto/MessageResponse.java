package com.teamwork.backend.message.dto;

import java.time.Instant;

public record MessageResponse(Long id, Long groupId, String content, Sender sender, Instant createdAt) {

	public record Sender(Long id, String fullName) {
	}

}
