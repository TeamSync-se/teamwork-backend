package com.teamwork.backend.notification.webpush;

import java.time.Clock;

import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
class WebPushConfiguration {

	static final String EXECUTOR = "webPushExecutor";

	private static final int WORKERS = 2;

	private static final int QUEUE_CAPACITY = 128;

	@Bean
	WebPushSettings webPushSettings(Environment environment) {
		return WebPushSettings.load(environment);
	}

	@Bean
	WebPushEndpointPolicy webPushEndpointPolicy(WebPushSettings settings) {
		return new WebPushEndpointPolicy(settings.allowedHosts(), SystemDefaultDnsResolver.INSTANCE);
	}

	@Bean
	@ConditionalOnProperty(name = "app.web-push.enabled", havingValue = "true")
	WebPushTransport webPushTransport(WebPushEndpointPolicy endpoints, WebPushSettings settings) {
		return new WebPushTransport(endpoints, settings.timeout(), WORKERS, null);
	}

	@Bean
	@ConditionalOnProperty(name = "app.web-push.enabled", havingValue = "true")
	WebPushSender webPushSender(WebPushSettings settings, WebPushTransport transport, JsonMapper json, Clock clock) {
		return new WebPushSender(settings, transport, json, clock);
	}

	@Bean(name = EXECUTOR, defaultCandidate = false)
	@ConditionalOnProperty(name = "app.web-push.enabled", havingValue = "true")
	@DependsOn({ "webPushTransport", "entityManagerFactory" })
	ThreadPoolTaskExecutor webPushExecutor() {
		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setThreadNamePrefix("web-push-");
		executor.setCorePoolSize(WORKERS);
		executor.setMaxPoolSize(WORKERS);
		executor.setQueueCapacity(QUEUE_CAPACITY);
		executor.setAwaitTerminationSeconds(2);
		return executor;
	}

}
