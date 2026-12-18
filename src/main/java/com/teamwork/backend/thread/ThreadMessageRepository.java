package com.teamwork.backend.thread;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ThreadMessageRepository extends JpaRepository<ThreadMessage, Long> {

	// Nạp người gửi cùng truy vấn để response không tốn thêm một truy vấn cho mỗi phản hồi.

	@EntityGraph(attributePaths = "sender")
	Page<ThreadMessage> findByGroupIdAndTargetTypeAndTargetId(Long groupId, ThreadTargetType targetType, Long targetId,
			Pageable pageable);

	@EntityGraph(attributePaths = "sender")
	List<ThreadMessage> findByGroupIdAndTargetTypeAndTargetIdAndCreatedAtGreaterThanEqual(Long groupId,
			ThreadTargetType targetType, Long targetId, Instant from, Pageable pageable);

	@EntityGraph(attributePaths = "sender")
	List<ThreadMessage> findByGroupIdAndTargetTypeAndTargetIdAndCreatedAtLessThanEqual(Long groupId,
			ThreadTargetType targetType, Long targetId, Instant to, Pageable pageable);

	@EntityGraph(attributePaths = "sender")
	List<ThreadMessage> findByGroupIdAndTargetTypeAndTargetIdAndCreatedAtBetween(Long groupId,
			ThreadTargetType targetType, Long targetId, Instant from, Instant to, Pageable pageable);

}
