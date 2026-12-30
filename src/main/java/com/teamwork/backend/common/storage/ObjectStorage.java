package com.teamwork.backend.common.storage;

import java.time.Duration;

import org.springframework.core.io.InputStreamSource;
import org.springframework.http.ContentDisposition;

/**
 * Giao diện lưu trữ đối tượng trên R2.
 * <p>
 * Không kiểm tra quyền truy cập; bên gọi phải kiểm tra trước khi thao tác.
 * {@code put} ném {@code BusinessException} với {@code EXTERNAL_SERVICE_ERROR} (502 hoặc 503) khi R2 lỗi hoặc không phản hồi;
 * {@code delete} để ngoại lệ của SDK đi qua cho bên gọi tự quyết định.
 */
public interface ObjectStorage {

	void put(String key, InputStreamSource content, long sizeBytes, String contentType);

	void delete(String key);

	PresignedUrl presignGet(String key, Duration ttl);

	PresignedUrl presignGet(String key, ContentDisposition disposition, String contentType, Duration ttl);

}
