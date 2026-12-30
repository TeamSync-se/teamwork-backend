package com.teamwork.backend.common.storage;

import java.net.URI;
import java.time.Duration;

import com.teamwork.backend.config.StorageProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@Configuration(proxyBeanMethods = false)
class R2ClientConfig {

	private static final Region REGION = Region.of("auto");

	@Bean
	S3Client r2Client(StorageProperties storage) {
		return S3Client.builder()
			.endpointOverride(endpoint(storage))
			.region(REGION)
			.credentialsProvider(credentials(storage))
			.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true)
				.chunkedEncodingEnabled(false).build())
			.requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
			.overrideConfiguration(config -> config.apiCallAttemptTimeout(Duration.ofSeconds(60))
				.apiCallTimeout(Duration.ofMinutes(2)))
			.build();
	}

	/** Ký URL ngay trong backend bằng khóa R2, không gọi mạng. */
	@Bean
	S3Presigner r2Presigner(StorageProperties storage) {
		return S3Presigner.builder()
			.endpointOverride(endpoint(storage))
			.region(REGION)
			.credentialsProvider(credentials(storage))
			.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
			.build();
	}

	private static URI endpoint(StorageProperties storage) {
		return URI.create("https://" + storage.accountId() + ".r2.cloudflarestorage.com");
	}

	private static StaticCredentialsProvider credentials(StorageProperties storage) {
		return StaticCredentialsProvider.create(
				AwsBasicCredentials.create(storage.accessKeyId(), storage.secretAccessKey()));
	}

}
