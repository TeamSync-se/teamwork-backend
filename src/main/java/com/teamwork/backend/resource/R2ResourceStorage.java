package com.teamwork.backend.resource;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import com.teamwork.backend.common.storage.ObjectStorage;
import com.teamwork.backend.common.storage.PresignedUrl;
import com.teamwork.backend.resource.dto.ResourceDownloadUrlResponse;
import org.springframework.http.ContentDisposition;
import org.springframework.stereotype.Component;

@Component
class R2ResourceStorage implements ResourceStorage {

	private final ObjectStorage objectStorage;

	R2ResourceStorage(ObjectStorage objectStorage) {
		this.objectStorage = objectStorage;
	}

	@Override
	public void put(String key, ResourceUpload upload) {
		this.objectStorage.put(key, upload.file(), upload.file().getSize(), upload.contentType());
	}

	@Override
	public void delete(String key) {
		this.objectStorage.delete(key);
	}

	@Override
	public ResourceDownloadUrlResponse presignDownload(String key, String fileName, Duration ttl) {
		// filename* giữ đúng tên có dấu; filename là bản ASCII cho trình duyệt cũ.
		ContentDisposition disposition = ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8)
			.build();
		return toResponse(this.objectStorage.presignGet(key, disposition, null, ttl));
	}

	@Override
	public ResourceDownloadUrlResponse presignPreview(String key, String fileName, String contentType, Duration ttl) {
		ContentDisposition disposition = ContentDisposition.inline().filename(fileName, StandardCharsets.UTF_8)
			.build();
		return toResponse(this.objectStorage.presignGet(key, disposition, contentType, ttl));
	}

	private static ResourceDownloadUrlResponse toResponse(PresignedUrl presigned) {
		return new ResourceDownloadUrlResponse(presigned.url(), presigned.expiresAt());
	}

}
