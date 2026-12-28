package com.teamwork.backend.resource;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.resource.dto.ResourceDownloadUrlResponse;
import com.teamwork.backend.resource.dto.ResourceResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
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

@Tag(name = "Tài nguyên")
@RestController
@RequestMapping("/api/groups/{groupId}/resources")
public class ResourceController {

	private final ResourceService service;

	ResourceController(ResourceService service) {
		this.service = service;
	}

	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
			content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
					schema = @Schema(implementation = UploadForm.class)))
	@Operation(summary = "Tải một tệp lên nhóm",
			description = "Gửi đúng một tệp tối đa 50 MiB. Kiểu cho phép gồm PDF, DOCX, PNG, JPG/JPEG, FIG và ZIP.")
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu groupId sai kiểu; VALIDATION_ERROR nếu file hoặc description không hợp lệ.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	@ApiResponse(responseCode = "413", description = "PAYLOAD_TOO_LARGE — tệp vượt 50 MiB.")
	@ApiResponse(responseCode = "502", description = "EXTERNAL_SERVICE_ERROR — dịch vụ lưu tệp trả lỗi.")
	@ApiResponse(responseCode = "503", description = "EXTERNAL_SERVICE_ERROR — dịch vụ lưu tệp không phản hồi.")
	@ApiResponse(responseCode = "500", description = "INTERNAL_ERROR — lỗi không lường trước ở backend.")
	public ResourceResponse upload(@PathVariable Long groupId, @CurrentUserId Long userId,
			@Parameter(hidden = true) @RequestParam MultiValueMap<String, MultipartFile> files,
			@Parameter(hidden = true) @RequestParam(required = false) String description) {
		return this.service.upload(groupId, userId, files, description);
	}

	@GetMapping
	@Operation(summary = "Xem danh sách tài nguyên của nhóm",
			description = "Tìm theo tên tệp bằng q; bỏ khoảng trắng hai đầu và không phân biệt hoa thường.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu groupId, page hoặc size sai kiểu; VALIDATION_ERROR nếu page/size ngoài khoảng.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	@ApiResponse(responseCode = "500", description = "INTERNAL_ERROR — lỗi không lường trước ở backend.")
	public PageResponse<ResourceResponse> list(@PathVariable Long groupId, @CurrentUserId Long userId,
			@RequestParam(defaultValue = "0") @Min(value = 0, message = "Số trang không được nhỏ hơn 0") int page,
			@RequestParam(defaultValue = "20") @Min(value = 1, message = "Số tài nguyên mỗi trang phải từ 1 đến 100")
			@Max(value = 100, message = "Số tài nguyên mỗi trang phải từ 1 đến 100") int size,
			@RequestParam(required = false) String q) {
		return this.service.list(groupId, userId, page, size, q);
	}

	@GetMapping("/{resourceId}")
	@Operation(summary = "Xem chi tiết tài nguyên")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — groupId hoặc resourceId không phải số nguyên.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — không tìm thấy nhóm/tài nguyên hoặc người gọi không thuộc nhóm.")
	@ApiResponse(responseCode = "500", description = "INTERNAL_ERROR — lỗi không lường trước ở backend.")
	public ResourceResponse get(@PathVariable Long groupId, @PathVariable Long resourceId,
			@CurrentUserId Long userId) {
		return this.service.get(groupId, resourceId, userId);
	}

	/** Trả URL trong JSON, không chuyển hướng: {@code fetch} sẽ tự đi theo {@code 302} và đọc cả tệp. */
	@GetMapping("/{resourceId}/download-url")
	@Operation(summary = "Lấy liên kết tải tài nguyên",
			description = "Trả URL tạm thời trong JSON.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — groupId hoặc resourceId không phải số nguyên.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — không tìm thấy nhóm/tài nguyên hoặc người gọi không thuộc nhóm.")
	@ApiResponse(responseCode = "500", description = "INTERNAL_ERROR — lỗi không lường trước ở backend.")
	public ResourceDownloadUrlResponse downloadUrl(@PathVariable Long groupId, @PathVariable Long resourceId,
			@CurrentUserId Long userId) {
		return this.service.createDownloadUrl(groupId, resourceId, userId);
	}

	@GetMapping("/{resourceId}/preview-url")
	@Operation(summary = "Lấy liên kết xem trước tài nguyên",
			description = "Trả URL tạm thời, có hạn 5 phút, trong JSON. Chỉ hỗ trợ PNG, JPG và PDF.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu groupId hoặc resourceId không phải số nguyên; PREVIEW_NOT_SUPPORTED nếu tệp không phải PNG, JPG hoặc PDF.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — không tìm thấy nhóm/tài nguyên hoặc người gọi không thuộc nhóm.")
	@ApiResponse(responseCode = "500", description = "INTERNAL_ERROR — lỗi không lường trước ở backend.")
	public ResourceDownloadUrlResponse previewUrl(@PathVariable Long groupId, @PathVariable Long resourceId,
			@CurrentUserId Long userId) {
		return this.service.createPreviewUrl(groupId, resourceId, userId);
	}

	/** Chỉ mô tả các phần multipart mà client gửi; controller vẫn dùng chung bộ kiểm tra tải tệp. */
	@Schema(name = "ResourceUploadForm")
	record UploadForm(
			@Schema(type = "string", format = "binary", requiredMode = Schema.RequiredMode.REQUIRED,
					description = "Một tệp, từ 1 byte đến 50 MiB. Tên tệp sau khi bỏ khoảng trắng dài 1–255 ký tự.")
			String file,

			@Schema(maxLength = 500, description = "Bỏ khoảng trắng hai đầu; bỏ qua hoặc chuỗi trắng thì lưu null.")
			String description) {
	}

}
