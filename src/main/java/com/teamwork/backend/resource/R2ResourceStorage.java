package com.teamwork.backend.resource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.temporal.ChronoUnit;

import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.config.StorageProperties;
import com.teamwork.backend.resource.dto.ResourceDownloadUrlResponse;
import org.springframework.http.ContentDisposition;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

@Component
class R2ResourceStorage implements ResourceStorage {

	private final S3Client client;
	private final S3Presigner presigner;
	private final String bucket;

	R2ResourceStorage(S3Client client, S3Presigner presigner, StorageProperties properties) {
		this.client = client;
		this.presigner = presigner;
		this.bucket = properties.bucket();
	}

	@Override
	public void put(String key, ResourceUpload upload) {
		try (InputStream stream = upload.file().getInputStream()) {
			PutObjectRequest request = PutObjectRequest.builder().bucket(this.bucket).key(key)
				.contentType(upload.contentType()).build();
			this.client.putObject(request, RequestBody.fromInputStream(stream, upload.file().getSize()));
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Không đọc được tệp tạm của yêu cầu tải lên", ex);
		}
		catch (S3Exception ex) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_ERROR);
		}
		catch (SdkClientException ex) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		}
	}

	@Override
	public void delete(String key) {
		this.client.deleteObject(DeleteObjectRequest.builder().bucket(this.bucket).key(key).build());
	}

	@Override
	public ResourceDownloadUrlResponse presignDownload(String key, String fileName, Duration ttl) {
		// filename* giữ đúng tên có dấu; filename là bản ASCII cho trình duyệt cũ.
		ContentDisposition disposition = ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8)
			.build();
		return presign(key, disposition, null, ttl);
	}

	@Override
	public ResourceDownloadUrlResponse presignPreview(String key, String fileName, String contentType, Duration ttl) {
		ContentDisposition disposition = ContentDisposition.inline().filename(fileName, StandardCharsets.UTF_8)
			.build();
		return presign(key, disposition, contentType, ttl);
	}

	private ResourceDownloadUrlResponse presign(String key, ContentDisposition disposition, String contentType,
			Duration ttl) {
		PresignedGetObjectRequest presigned = this.presigner.presignGetObject(request -> request
			.signatureDuration(ttl)
			.getObjectRequest(get -> {
				get.bucket(this.bucket).key(key).responseContentDisposition(disposition.toString());
				if (contentType != null) {
					get.responseContentType(contentType);
				}
			}));
		// R2 tính hạn từ X-Amz-Date, vốn đã bỏ phần lẻ của giây, nên URL hết hiệu lực đúng ở giây tròn này.
		return new ResourceDownloadUrlResponse(presigned.url().toString(),
				presigned.expiration().truncatedTo(ChronoUnit.SECONDS));
	}

}
