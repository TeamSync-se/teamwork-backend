package com.teamwork.backend.user;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * Tài khoản người dùng, ánh xạ bảng {@code users} (migration {@code V1__create_users_table.sql}).
 * <p>
 * Email luôn được lưu ở dạng chữ thường; service chuẩn hóa bằng {@link #normalizeEmail(String)} trước khi tạo entity
 * và trước khi tìm theo email.
 * <p>
 * Hibernate ghi toàn bộ cột khi cập nhật, nên mọi thao tác sửa {@code User} phải đọc bằng
 * {@link UserRepository#findByIdForUpdate(Long)} để tránh ghi đè thay đổi đồng thời (cả #36).
 */
@Entity
@Table(name = "users")
public class User {

	/**
	 * Tên PostgreSQL tự đặt cho ràng buộc {@code UNIQUE} của cột {@code email} trong migration V1 (theo mẫu
	 * {@code <bảng>_<cột>_key}).
	 */
	public static final String EMAIL_UNIQUE_CONSTRAINT = "users_email_key";

	/**
	 * Dạng chuẩn của một email: bỏ khoảng trắng ở hai đầu và chuyển về chữ thường, nên "A@Example.com" và
	 * "a@example.com" là cùng một email. CSDL so sánh có phân biệt hoa thường, nên mọi email lưu vào hoặc dùng để tìm
	 * trong bảng {@code users} và {@code invitations} phải đi qua hàm này.
	 */
	public static String normalizeEmail(String email) {
		return email.strip().toLowerCase(Locale.ROOT);
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "full_name", nullable = false, length = 100)
	private String fullName;

	@Column(name = "email", nullable = false, unique = true)
	private String email;

	@Column(name = "password_hash", nullable = false)
	private String passwordHash;

	@Column(name = "avatar_key", length = 500)
	private String avatarKey;

	/**
	 * Cột {@code created_at} có kiểu {@code TIMESTAMP} (không kèm múi giờ). Hibernate gửi {@code Instant} theo
	 * giờ UTC, nên giá trị lưu là giờ UTC dù máy chạy backend ở múi giờ nào ({@code AuthControllerTests}
	 * kiểm tra điều này).
	 */
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected User() {
	}

	public User(String fullName, String email, String passwordHash) {
		this.fullName = fullName;
		this.email = email;
		this.passwordHash = passwordHash;
	}

	/** Bỏ phần lẻ của giây, để thời điểm trả về ngay sau khi tạo giống hệt thời điểm đọc lại từ CSDL. */
	@PrePersist
	void onCreate() {
		this.createdAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
	}

	/** {@code fullName} phải đã được kiểm tra và bỏ khoảng trắng ở hai đầu. */
	public void changeFullName(String fullName) {
		this.fullName = fullName;
	}

	/** {@code passwordHash} phải là mã băm của {@code PasswordEncoder}, không phải mật khẩu gốc. */
	public void changePasswordHash(String passwordHash) {
		this.passwordHash = passwordHash;
	}

	public void changeAvatarKey(String avatarKey) {
		this.avatarKey = avatarKey;
	}

	public Long getId() {
		return this.id;
	}

	public String getFullName() {
		return this.fullName;
	}

	public String getEmail() {
		return this.email;
	}

	public String getPasswordHash() {
		return this.passwordHash;
	}

	public String getAvatarKey() {
		return this.avatarKey;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

}
