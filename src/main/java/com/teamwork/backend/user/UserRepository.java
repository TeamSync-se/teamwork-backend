package com.teamwork.backend.user;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, Long> {

	/** {@code email} phải đã được chuẩn hóa về chữ thường, vì CSDL so sánh có phân biệt hoa thường. */
	boolean existsByEmail(String email);

	/** {@code email} phải đã được chuẩn hóa về chữ thường, như {@link #existsByEmail(String)}. */
	Optional<User> findByEmail(String email);

	/**
	 * Đọc người dùng và khóa dòng tới khi giao dịch kết thúc ({@code SELECT ... FOR UPDATE}), dùng khi sửa
	 * {@link User} để tránh ghi đè thay đổi đồng thời (#69, #36). Cần gọi trong giao dịch.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select u from User u where u.id = :id")
	Optional<User> findByIdForUpdate(@Param("id") Long id);

}
