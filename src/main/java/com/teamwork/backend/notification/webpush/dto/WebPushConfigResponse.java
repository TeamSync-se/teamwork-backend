package com.teamwork.backend.notification.webpush.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record WebPushConfigResponse(boolean enabled, @Schema(types = { "string", "null" }) String publicKey) {
}
