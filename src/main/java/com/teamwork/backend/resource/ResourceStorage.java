package com.teamwork.backend.resource;

import java.time.Duration;

import com.teamwork.backend.resource.dto.ResourceDownloadUrlResponse;

interface ResourceStorage {

	void put(String key, ResourceUpload upload);

	void delete(String key);

	/**
	 * Ký URL đọc đúng đối tượng {@code key}, có hạn {@code ttl}. Mở URL thì trình duyệt tải tệp về với tên
	 * {@code fileName}. Không kiểm tra quyền: người gọi phải kiểm tra trước.
	 */
	ResourceDownloadUrlResponse presignDownload(String key, String fileName, Duration ttl);

	/**
	 * Ký URL đọc đúng đối tượng {@code key}, có hạn {@code ttl}. Mở URL thì trình duyệt hiển thị tệp trực tiếp
	 * theo {@code contentType} và tên {@code fileName} thay vì tải về. Không kiểm tra quyền: người gọi phải kiểm tra
	 * trước.
	 */
	ResourceDownloadUrlResponse presignPreview(String key, String fileName, String contentType, Duration ttl);

}
