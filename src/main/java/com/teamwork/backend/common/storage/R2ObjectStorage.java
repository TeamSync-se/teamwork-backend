package com.teamwork.backend.common.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.config.StorageProperties;
import org.springframework.core.io.InputStreamSource;
import org.springframework.http.ContentDisposition;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.ContentStreamProvider;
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
		PutObjectRequest request = PutObjectRequest.builder().bucket(this.bucket).key(key)
			.contentType(contentType).build();
		List<InputStream> opened = new ArrayList<>();
		// Mở luồng mới mỗi lần SDK yêu cầu để retry hoạt động với luồng không hỗ trợ mark/reset.
		ContentStreamProvider provider = () -> {
			try {
				InputStream stream = content.getInputStream();
				opened.add(stream);
				return stream;
			}
			catch (IOException ex) {
				throw new UncheckedIOException("Không đọc được tệp tạm của yêu cầu tải lên", ex);
			}
		};
		try {
			this.client.putObject(request, RequestBody.fromContentProvider(provider, sizeBytes, contentType));
		}
		catch (S3Exception ex) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_ERROR);
		}
		catch (SdkClientException ex) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
		}
		finally {
			// Đóng mọi luồng đã mở, kể cả luồng của lần gửi lỗi, để tệp tạm xóa được ngay.
			for (InputStream stream : opened) {
				try {
					stream.close();
				}
				catch (IOException ignored) {
					// Đã gửi xong hoặc đã có lỗi chính; lỗi đóng luồng không đổi kết quả.
				}
			}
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
