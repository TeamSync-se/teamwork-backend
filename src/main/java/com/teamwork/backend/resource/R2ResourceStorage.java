package com.teamwork.backend.resource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.config.StorageProperties;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

@Component
class R2ResourceStorage implements ResourceStorage {

	private final S3Client client;
	private final String bucket;

	R2ResourceStorage(S3Client client, StorageProperties properties) {
		this.client = client;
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

}
