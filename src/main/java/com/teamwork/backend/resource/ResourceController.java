package com.teamwork.backend.resource;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.resource.dto.ResourceDownloadUrlResponse;
import com.teamwork.backend.resource.dto.ResourceResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/groups/{groupId}/resources")
public class ResourceController {

	private final ResourceService service;

	ResourceController(ResourceService service) {
		this.service = service;
	}

	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	public ResourceResponse upload(@PathVariable Long groupId, @CurrentUserId Long userId,
			@RequestParam MultiValueMap<String, MultipartFile> files,
			@RequestParam(required = false) String description) {
		return this.service.upload(groupId, userId, files, description);
	}

	@GetMapping
	public PageResponse<ResourceResponse> list(@PathVariable Long groupId, @CurrentUserId Long userId,
			@RequestParam(defaultValue = "0") @Min(value = 0, message = "Số trang không được nhỏ hơn 0") int page,
			@RequestParam(defaultValue = "20") @Min(value = 1, message = "Số tài nguyên mỗi trang phải từ 1 đến 100")
			@Max(value = 100, message = "Số tài nguyên mỗi trang phải từ 1 đến 100") int size,
			@RequestParam(required = false) String q) {
		return this.service.list(groupId, userId, page, size, q);
	}

	@GetMapping("/{resourceId}")
	public ResourceResponse get(@PathVariable Long groupId, @PathVariable Long resourceId,
			@CurrentUserId Long userId) {
		return this.service.get(groupId, resourceId, userId);
	}

	/** Trả URL trong JSON, không chuyển hướng: {@code fetch} sẽ tự đi theo {@code 302} và đọc cả tệp. */
	@GetMapping("/{resourceId}/download-url")
	public ResourceDownloadUrlResponse downloadUrl(@PathVariable Long groupId, @PathVariable Long resourceId,
			@CurrentUserId Long userId) {
		return this.service.createDownloadUrl(groupId, resourceId, userId);
	}

	@GetMapping("/{resourceId}/preview-url")
	public ResourceDownloadUrlResponse previewUrl(@PathVariable Long groupId, @PathVariable Long resourceId,
			@CurrentUserId Long userId) {
		return this.service.createPreviewUrl(groupId, resourceId, userId);
	}

}
