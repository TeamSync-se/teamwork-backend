package com.teamwork.backend.user;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.error.FieldErrorDetail;
import com.teamwork.backend.common.error.FieldValidationException;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartFile;

record AvatarUpload(MultipartFile file, String contentType) {

	private static final long MAX_FILE_BYTES = 5L * 1024 * 1024;

	private static final byte[] PNG_SIGNATURE = { (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A };

	static AvatarUpload validate(MultiValueMap<String, MultipartFile> parts) {
		List<MultipartFile> files = parts.get("file");
		if (files == null || files.isEmpty()) {
			throw invalid("Vui lòng chọn ảnh đại diện để tải lên");
		}
		if (files.size() != 1 || parts.size() != 1) {
			throw invalid("Mỗi lần tải lên chỉ nhận một tệp");
		}
		MultipartFile file = files.getFirst();
		if (file.isEmpty()) {
			throw invalid("Tệp tải lên rỗng");
		}
		if (file.getSize() > MAX_FILE_BYTES) {
			throw new BusinessException(CommonErrorCode.PAYLOAD_TOO_LARGE);
		}
		String contentType = detectImageType(file);
		if (contentType == null) {
			throw invalid("Ảnh đại diện phải là tệp JPG hoặc PNG");
		}
		return new AvatarUpload(file, contentType);
	}

	private static String detectImageType(MultipartFile file) {
		byte[] header;
		try (InputStream input = file.getInputStream()) {
			header = input.readNBytes(PNG_SIGNATURE.length);
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		if (isJpeg(header)) {
			return "image/jpeg";
		}
		if (isPng(header)) {
			return "image/png";
		}
		return null;
	}

	private static boolean isJpeg(byte[] header) {
		return header.length >= 3 && (header[0] & 0xFF) == 0xFF && (header[1] & 0xFF) == 0xD8
				&& (header[2] & 0xFF) == 0xFF;
	}

	private static boolean isPng(byte[] header) {
		if (header.length < PNG_SIGNATURE.length) {
			return false;
		}
		for (int i = 0; i < PNG_SIGNATURE.length; i++) {
			if (header[i] != PNG_SIGNATURE[i]) {
				return false;
			}
		}
		return true;
	}

	private static FieldValidationException invalid(String message) {
		return new FieldValidationException(List.of(new FieldErrorDetail("file", message)));
	}

}
