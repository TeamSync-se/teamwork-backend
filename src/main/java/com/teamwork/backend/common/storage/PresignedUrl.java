package com.teamwork.backend.common.storage;

import java.time.Instant;

public record PresignedUrl(String url, Instant expiresAt) {
}
