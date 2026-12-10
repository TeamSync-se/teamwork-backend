package com.teamwork.backend.task;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TaskRepository extends JpaRepository<Task, Long>, JpaSpecificationExecutor<Task> {

	/** Tìm nhiệm vụ theo cặp {@code id} và {@code groupId} để không làm lộ nhiệm vụ của nhóm khác. */
	Optional<Task> findByIdAndGroupId(Long id, Long groupId);

	/**
	 * Tìm và khóa dòng nhiệm vụ ({@code SELECT ... FOR UPDATE}) theo cặp {@code id} và {@code groupId} để tuần tự hóa
	 * các yêu cầu cập nhật từng phần đồng thời, tránh ghi đè mất dữ liệu đã sửa.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select t from Task t where t.id = :id and t.groupId = :groupId")
	Optional<Task> findByIdAndGroupIdForUpdate(@Param("id") Long id, @Param("groupId") Long groupId);

	/**
	 * Lấy {@code assigneeId} của nhiệm vụ theo cặp {@code id} và {@code groupId} mà không khóa dòng và không nạp
	 * thực thể {@link Task} vào persistence context trước bước khóa cập nhật.
	 */
	@Query("select t.assigneeId from Task t where t.id = :id and t.groupId = :groupId")
	Optional<Long> findAssigneeIdByIdAndGroupId(@Param("id") Long id, @Param("groupId") Long groupId);

}
