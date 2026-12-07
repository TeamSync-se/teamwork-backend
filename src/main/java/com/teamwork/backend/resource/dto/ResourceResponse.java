package com.teamwork.backend.resource.dto;

import java.time.Instant;

public record ResourceResponse(Long id, String fileName, String description, String contentType, long sizeBytes,
		Uploader uploader, Instant createdAt) {

	public record Uploader(Long id, String fullName) {
	}

}
