package com.teamwork.backend.message;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MessageRepository extends JpaRepository<Message, Long> {

	// Nạp người gửi cùng truy vấn để response không tốn thêm một truy vấn cho mỗi tin nhắn.

	@EntityGraph(attributePaths = "sender")
	Page<Message> findByGroupId(Long groupId, Pageable pageable);

	/** Spring Data tự thoát {@code %} và {@code _} trong {@code content}, nên chúng được so như ký tự thường. */
	@EntityGraph(attributePaths = "sender")
	Page<Message> findByGroupIdAndContentContainingIgnoreCase(Long groupId, String content, Pageable pageable);

	@EntityGraph(attributePaths = "sender")
	List<Message> findByGroupIdAndCreatedAtGreaterThanEqual(Long groupId, Instant from, Pageable pageable);

	@EntityGraph(attributePaths = "sender")
	List<Message> findByGroupIdAndCreatedAtLessThanEqual(Long groupId, Instant to, Pageable pageable);

	@EntityGraph(attributePaths = "sender")
	List<Message> findByGroupIdAndCreatedAtBetween(Long groupId, Instant from, Instant to, Pageable pageable);

}
