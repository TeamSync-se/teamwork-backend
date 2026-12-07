package com.teamwork.backend.resource;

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

@Configuration(proxyBeanMethods = false)
class R2ClientConfig {

	@Bean
	S3Client r2Client(StorageProperties storage) {
		return S3Client.builder()
			.endpointOverride(URI.create("https://" + storage.accountId() + ".r2.cloudflarestorage.com"))
			.region(Region.of("auto"))
			.credentialsProvider(StaticCredentialsProvider.create(
					AwsBasicCredentials.create(storage.accessKeyId(), storage.secretAccessKey())))
			.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true)
				.chunkedEncodingEnabled(false).build())
			.requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
			.overrideConfiguration(config -> config.apiCallAttemptTimeout(Duration.ofSeconds(60))
				.apiCallTimeout(Duration.ofMinutes(2)))
			.build();
	}

}
