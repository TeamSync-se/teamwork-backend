package com.teamwork.backend.thread.dto;

import java.time.Instant;

import com.teamwork.backend.thread.ThreadTargetType;

public record ThreadMessageResponse(Long id, Long groupId, ThreadTargetType targetType, Long targetId, String content,
		Sender sender, Instant createdAt) {

	public record Sender(Long id, String fullName) {
	}

}
