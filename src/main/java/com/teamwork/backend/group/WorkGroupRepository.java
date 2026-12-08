package com.teamwork.backend.group;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WorkGroupRepository extends JpaRepository<WorkGroup, Long> {

	/**
	 * Đọc nhóm và khóa dòng tới khi giao dịch kết thúc ({@code SELECT ... FOR UPDATE}), dùng khi sửa nhóm (#15). Một
	 * giao dịch khác sửa cùng nhóm phải chờ ở bước đọc này, rồi đọc được dữ liệu vừa commit; nếu không khóa, nó sẽ
	 * ghi đè trường mà nó không gửi bằng giá trị cũ đã đọc trước đó. Cần gọi trong giao dịch.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select g from WorkGroup g where g.id = :id")
	Optional<WorkGroup> findByIdForUpdate(@Param("id") Long id);

}
