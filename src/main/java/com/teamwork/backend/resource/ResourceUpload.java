package com.teamwork.backend.resource;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.error.FieldErrorDetail;
import com.teamwork.backend.common.error.FieldValidationException;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartFile;

record ResourceUpload(MultipartFile file, String fileName, String contentType, String description) {

	private static final long MAX_FILE_BYTES = 50L * 1024 * 1024;

	private static final Map<String, String> CONTENT_TYPES = Map.of(
			"pdf", "application/pdf", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
			"png", "image/png", "jpg", "image/jpeg", "jpeg", "image/jpeg", "fig", "application/octet-stream",
			"zip", "application/zip");

	static ResourceUpload validate(MultiValueMap<String, MultipartFile> parts, String description) {
		List<MultipartFile> files = parts.get("file");
		if (files == null || files.isEmpty()) {
			throw invalid("file", "Vui lòng chọn tệp để tải lên");
		}
		if (files.size() != 1 || parts.size() != 1) {
			throw invalid("file", "Mỗi lần tải lên chỉ nhận một tệp");
		}
		MultipartFile file = files.getFirst();
		if (file.isEmpty()) {
			throw invalid("file", "Tệp tải lên rỗng");
		}
		if (file.getSize() > MAX_FILE_BYTES) {
			throw new BusinessException(CommonErrorCode.PAYLOAD_TOO_LARGE);
		}
		String original = file.getOriginalFilename();
		String path = original == null ? "" : original.replace('\\', '/');
		String name = path.substring(path.lastIndexOf('/') + 1).strip();
		if (name.isEmpty() || name.codePointCount(0, name.length()) > 255 || name.indexOf('\0') >= 0) {
			throw invalid("file", "Tên tệp phải có từ 1 đến 255 ký tự hợp lệ");
		}
		int dot = name.lastIndexOf('.');
		String extension = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
		String type = CONTENT_TYPES.get(extension);
		if (type == null) {
			throw invalid("file", "Chỉ hỗ trợ tệp PDF, DOCX, PNG, JPG, FIG, ZIP");
		}
		String normalized = description == null ? "" : description.strip();
		if (normalized.codePointCount(0, normalized.length()) > 500 || normalized.indexOf('\0') >= 0) {
			throw invalid("description", "Mô tả chỉ được chứa tối đa 500 ký tự hợp lệ");
		}
		return new ResourceUpload(file, name, type, normalized.isEmpty() ? null : normalized);
	}

	private static FieldValidationException invalid(String field, String message) {
		return new FieldValidationException(List.of(new FieldErrorDetail(field, message)));
	}

}
