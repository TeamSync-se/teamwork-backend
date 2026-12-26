package com.teamwork.backend.user;

import java.time.Duration;

import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.storage.ObjectStorage;
import com.teamwork.backend.user.dto.UpdateUserRequest;
import com.teamwork.backend.user.dto.UserResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

	static final Duration AVATAR_URL_TTL = Duration.ofHours(1);

	private final UserRepository userRepository;

	private final ObjectStorage storage;

	public UserService(UserRepository userRepository, ObjectStorage storage) {
		this.userRepository = userRepository;
		this.storage = storage;
	}

	/**
	 * Thông tin người đang đăng nhập, để frontend kiểm tra phiên.
	 *
	 * @param userId id lấy từ token, không lấy từ dữ liệu frontend gửi lên
	 * @throws BusinessException với mã {@code UNAUTHORIZED} khi token còn hạn nhưng tài khoản không còn tồn tại;
	 * frontend nhận 401 thì xóa token và chuyển về trang Đăng nhập
	 */
	@Transactional(readOnly = true)
	public UserResponse getCurrentUser(Long userId) {
		return this.userRepository.findById(userId)
			.map(this::toResponse)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
	}

	/**
	 * Cập nhật thông tin cá nhân của người đang đăng nhập (FR-03, UC02 kịch bản 5a). Chỉ họ tên được đổi; email và
	 * mật khẩu giữ nguyên. Token đang dùng vẫn hợp lệ vì token không chứa họ tên.
	 *
	 * @param userId id lấy từ token, không lấy từ dữ liệu frontend gửi lên
	 * @throws BusinessException với mã {@code UNAUTHORIZED} khi token còn hạn nhưng tài khoản không còn tồn tại, như
	 * {@link #getCurrentUser(Long)}
	 */
	@Transactional
	public UserResponse updateCurrentUser(Long userId, UpdateUserRequest request) {
		User user = this.userRepository.findByIdForUpdate(userId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
		user.changeFullName(request.fullName());
		return toResponse(user);
	}

	UserResponse toResponse(User user) {
		String avatarKey = user.getAvatarKey();
		String avatarUrl = avatarKey == null ? null : this.storage.presignGet(avatarKey, AVATAR_URL_TTL).url();
		return UserResponse.from(user, avatarUrl);
	}

}
