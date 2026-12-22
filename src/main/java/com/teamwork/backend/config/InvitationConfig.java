package com.teamwork.backend.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Bật {@link InvitationProperties} để thời hạn lời mời sai thì backend dừng ngay khi khởi động. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(InvitationProperties.class)
public class InvitationConfig {

}
