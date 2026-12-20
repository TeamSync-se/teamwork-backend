package com.teamwork.backend;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Bảo vệ cấu hình {@code argLine} trong {@code pom.xml} (#88): JVM chạy test phải khởi động với múi giờ UTC. Thiếu cấu
 * hình này thì trên Windows đặt giờ Việt Nam, JVM dùng tên cũ {@code Asia/Saigon} mà PostgreSQL 17 không nhận, mọi test
 * cần CSDL đều lỗi; CI chạy Linux giờ UTC nên không tự phát hiện được.
 */
class TestJvmTimeZoneTests {

	@Test
	void testJvmStartsInUtc() {
		assertThat(System.getProperty("user.timezone"))
			.as("Chạy test qua ./mvnw test, hoặc thêm -Duser.timezone=UTC vào VM options của IDE (xem README)")
			.isEqualTo("UTC");
	}

}
