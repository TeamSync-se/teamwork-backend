package com.teamwork.backend.user;

import java.util.UUID;

import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.storage.ObjectStorage;
import com.teamwork.backend.user.dto.UserResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartFile;

/**
 * Đặt, thay thế và xóa ảnh đại diện của người đang đăng nhập (#69). Không dùng {@code @Transactional} trên các
 * phương thức công khai để không giữ giao dịch CSDL trong lúc gọi R2.
 */
@Service
public class AvatarService {

	private static final Logger log = LoggerFactory.getLogger(AvatarService.class);

	private final UserRepository users;
	private final UserService userService;
	private final ObjectStorage storage;
	private final TransactionTemplate transaction;

	AvatarService(UserRepository users, UserService userService, ObjectStorage storage,
			PlatformTransactionManager transactions) {
		this.users = users;
		this.userService = userService;
		this.storage = storage;
		this.transaction = new TransactionTemplate(transactions);
		this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	public UserResponse change(Long userId, MultiValueMap<String, MultipartFile> parts) {
		if (!this.users.existsById(userId)) {
			throw new BusinessException(CommonErrorCode.UNAUTHORIZED);
		}
		AvatarUpload upload = AvatarUpload.validate(parts);
		String key = "avatars/" + UUID.randomUUID();
		try {
			this.storage.put(key, upload.file(), upload.file().getSize(), upload.contentType());
		}
		catch (RuntimeException failure) {
			deleteQuietlyOnFailure(key, failure);
			throw failure;
		}
		SaveResult saved;
		try {
			saved = this.transaction.execute(status -> {
				User user = this.users.findByIdForUpdate(userId)
					.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
				String oldKey = user.getAvatarKey();
				user.changeAvatarKey(key);
				this.users.saveAndFlush(user);
				return new SaveResult(oldKey, this.userService.toResponse(user));
			});
		}
		catch (RuntimeException failure) {
			cleanupAfterSaveFailure(userId, key, failure);
			throw failure;
		}
		deleteOldKeyQuietly(saved.oldKey());
		return saved.response();
	}

	public UserResponse remove(Long userId) {
		SaveResult saved = this.transaction.execute(status -> {
			User user = this.users.findByIdForUpdate(userId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
			String oldKey = user.getAvatarKey();
			user.changeAvatarKey(null);
			return new SaveResult(oldKey, this.userService.toResponse(user));
		});
		deleteOldKeyQuietly(saved.oldKey());
		return saved.response();
	}

	private void deleteQuietlyOnFailure(String key, RuntimeException failure) {
		try {
			// R2 có thể đã lưu tệp dù phản hồi PUT bị mất.
			this.storage.delete(key);
		}
		catch (RuntimeException cleanupFailure) {
			failure.addSuppressed(cleanupFailure);
		}
	}

	private void cleanupAfterSaveFailure(Long userId, String newKey, RuntimeException failure) {
		boolean shouldDelete;
		try {
			shouldDelete = Boolean.TRUE.equals(this.transaction.execute(status -> this.users.findByIdForUpdate(userId)
				.map(user -> !newKey.equals(user.getAvatarKey()))
				.orElse(true)));
		}
		catch (RuntimeException readFailure) {
			log.warn("Không thể kiểm tra lại avatar_key của người dùng {} sau lỗi lưu; giữ tệp {}", userId, newKey,
					readFailure);
			failure.addSuppressed(readFailure);
			return;
		}
		if (shouldDelete) {
			deleteQuietlyOnFailure(newKey, failure);
		}
	}

	private void deleteOldKeyQuietly(String oldKey) {
		if (oldKey == null) {
			return;
		}
		try {
			this.storage.delete(oldKey);
		}
		catch (RuntimeException ex) {
			log.warn("Không thể xóa ảnh đại diện cũ {}", oldKey, ex);
		}
	}

	private record SaveResult(String oldKey, UserResponse response) {
	}

}
