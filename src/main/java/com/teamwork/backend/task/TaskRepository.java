package com.teamwork.backend.task;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TaskRepository extends JpaRepository<Task, Long> {

	/** Tìm nhiệm vụ theo cặp {@code id} và {@code groupId} để không làm lộ nhiệm vụ của nhóm khác. */
	Optional<Task> findByIdAndGroupId(Long id, Long groupId);

}
