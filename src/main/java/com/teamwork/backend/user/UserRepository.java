package com.teamwork.backend.user;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface UserRepository extends JpaRepository<User, Long> {

	/** {@code email} phải đã được chuẩn hóa về chữ thường, vì CSDL so sánh có phân biệt hoa thường. */
	boolean existsByEmail(String email);

	/** {@code email} phải đã được chuẩn hóa về chữ thường, như {@link #existsByEmail(String)}. */
	Optional<User> findByEmail(String email);

	/** Khóa dòng của người dùng tới hết giao dịch, để hai lần đổi mật khẩu cùng lúc phải chạy lần lượt. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT u FROM User u WHERE u.id = :id")
	Optional<User> findByIdForUpdate(Long id);

}
