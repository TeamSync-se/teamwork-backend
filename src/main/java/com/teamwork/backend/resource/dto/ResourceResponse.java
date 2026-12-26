package com.teamwork.backend.resource.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

public record ResourceResponse(Long id, String fileName, @Schema(types = { "string", "null" }) String description, String contentType, long sizeBytes,
		Uploader uploader, Instant createdAt) {

	public record Uploader(Long id, String fullName) {
	}

}
