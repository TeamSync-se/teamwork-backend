package com.teamwork.backend.resource.dto;

import java.time.Instant;

/**
 * URL ký sẵn để trình duyệt tải xuống hoặc xem trước một tệp trực tiếp từ R2.
 *
 * @param url URL chỉ đọc được đúng một đối tượng, hết hiệu lực từ {@code expiresAt}
 * @param expiresAt thời điểm R2 bắt đầu từ chối {@code url}
 */
public record ResourceDownloadUrlResponse(String url, Instant expiresAt) {
}
