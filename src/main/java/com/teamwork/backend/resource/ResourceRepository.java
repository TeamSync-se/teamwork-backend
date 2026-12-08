package com.teamwork.backend.resource;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ResourceRepository extends JpaRepository<Resource, Long> {

	// Nạp người tải lên cùng truy vấn để response không tốn thêm một truy vấn cho mỗi tài nguyên.

	@EntityGraph(attributePaths = "uploader")
	Page<Resource> findByGroupId(Long groupId, Pageable pageable);

	/** Spring Data tự thoát {@code %} và {@code _} trong {@code fileName}, nên chúng được so như ký tự thường. */
	@EntityGraph(attributePaths = "uploader")
	Page<Resource> findByGroupIdAndFileNameContainingIgnoreCase(Long groupId, String fileName, Pageable pageable);

	@EntityGraph(attributePaths = "uploader")
	Optional<Resource> findByIdAndGroupId(Long id, Long groupId);

}
