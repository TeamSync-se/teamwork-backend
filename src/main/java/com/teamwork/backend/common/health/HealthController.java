package com.teamwork.backend.common.health;

import com.teamwork.backend.common.health.dto.HealthResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cho frontend kiểm tra backend còn chạy. Không cần đăng nhập và không kiểm tra cơ sở dữ liệu: chỉ xác nhận
 * ứng dụng đang nhận request.
 */
@Tag(name = "Hệ thống")
@RestController
@RequestMapping("/api/health")
public class HealthController {

	@GetMapping
	@Operation(summary = "Kiểm tra backend đang chạy")
	@SecurityRequirements
	public HealthResponse health() {
		return new HealthResponse("UP");
	}

}
