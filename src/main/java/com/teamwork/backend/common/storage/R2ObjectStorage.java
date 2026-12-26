package com.teamwork.backend.common.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.temporal.ChronoUnit;

import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.config.StorageProperties;
import org.springframework.core.io.InputStreamSource;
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
class R2ObjectStorage implements ObjectStorage {

	private final S3Client client;
	private final S3Presigner presigner;
	private final String bucket;

	R2ObjectStorage(S3Client client, S3Presigner presigner, StorageProperties properties) {
		this.client = client;
		this.presigner = presigner;
		this.bucket = properties.bucket();
	}

	@Override
	public void put(String key, InputStreamSource content, long sizeBytes, String contentType) {
		try (InputStream stream = content.getInputStream()) {
			PutObjectRequest request = PutObjectRequest.builder().bucket(this.bucket).key(key)
				.contentType(contentType).build();
			this.client.putObject(request, RequestBody.fromInputStream(stream, sizeBytes));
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
	public PresignedUrl presignGet(String key, Duration ttl) {
		return presignGet(key, null, null, ttl);
	}

	@Override
	public PresignedUrl presignGet(String key, ContentDisposition disposition, String contentType, Duration ttl) {
		PresignedGetObjectRequest presigned = this.presigner.presignGetObject(request -> request
			.signatureDuration(ttl)
			.getObjectRequest(get -> {
				get.bucket(this.bucket).key(key);
				if (disposition != null) {
					get.responseContentDisposition(disposition.toString());
				}
				if (contentType != null) {
					get.responseContentType(contentType);
				}
			}));
		// R2 tính hạn từ X-Amz-Date, vốn đã bỏ phần lẻ của giây, nên URL hết hiệu lực đúng ở giây tròn này.
		return new PresignedUrl(presigned.url().toString(),
				presigned.expiration().truncatedTo(ChronoUnit.SECONDS));
	}

}
