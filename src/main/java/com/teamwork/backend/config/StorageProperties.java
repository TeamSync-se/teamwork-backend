package com.teamwork.backend.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Cấu hình Cloudflare R2 (lưu tệp), đọc từ các khóa {@code app.storage.*} trong {@code application.properties},
 * lấy giá trị từ các biến môi trường {@code R2_*}.
 *
 * @param accountId mã tài khoản Cloudflare sở hữu bucket ({@code R2_ACCOUNT_ID})
 * @param accessKeyId Access Key ID của token R2 ({@code R2_ACCESS_KEY_ID})
 * @param secretAccessKey Secret Access Key đi kèm ({@code R2_SECRET_ACCESS_KEY})
 * @param bucket tên bucket lưu tệp ({@code R2_BUCKET})
 */
@Validated
@ConfigurationProperties("app.storage")
public record StorageProperties(
		@NotBlank(message = "Chưa đặt biến môi trường R2_ACCOUNT_ID, xem README.md") String accountId,
		@NotBlank(message = "Chưa đặt biến môi trường R2_ACCESS_KEY_ID, xem README.md") String accessKeyId,
		@NotBlank(message = "Chưa đặt biến môi trường R2_SECRET_ACCESS_KEY, xem README.md") String secretAccessKey,
		@NotBlank(message = "Chưa đặt biến môi trường R2_BUCKET, xem README.md") String bucket) {

	/** Không đưa khóa vào log. */
	@Override
	public String toString() {
		return "StorageProperties[accountId=" + this.accountId + ", accessKeyId=******, secretAccessKey=******, bucket="
				+ this.bucket + "]";
	}

}
