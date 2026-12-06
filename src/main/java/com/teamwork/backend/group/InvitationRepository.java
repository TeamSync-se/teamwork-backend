package com.teamwork.backend.group;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Lời mời vào nhóm (#13). Mọi tham số email phải đã được chuẩn hóa về chữ thường, vì CSDL so sánh có phân biệt hoa
 * thường.
 */
public interface InvitationRepository extends JpaRepository<Invitation, Long> {

	boolean existsByGroupIdAndInviteeEmailAndStatus(Long groupId, String inviteeEmail, InvitationStatus status);

	/**
	 * Lời mời đang chờ gửi tới {@code inviteeEmail}, lời mời gửi gần nhất đứng đầu. Nhóm và người gửi được tải cùng
	 * câu truy vấn để danh sách không phát sinh N+1 truy vấn. {@code created_at} chỉ lưu đến giây, nên xếp thêm theo
	 * id để thứ tự luôn cố định.
	 */
	@Query("""
			select i from Invitation i join fetch i.group join fetch i.inviter
			where i.inviteeEmail = :inviteeEmail and i.status = com.teamwork.backend.group.InvitationStatus.PENDING
			order by i.createdAt desc, i.id desc
			""")
	List<Invitation> findPendingByInviteeEmail(@Param("inviteeEmail") String inviteeEmail);

	/**
	 * Tìm và khóa dòng lời mời ({@code SELECT ... FOR UPDATE}) theo cặp id và email người được mời, để hai lần phản
	 * hồi cùng lúc (bấm "Tham gia nhóm" hai lần) chạy lần lượt: lần sau thấy lời mời đã xử lý. Tìm theo cả email nên
	 * lời mời của người khác trả rỗng như lời mời không tồn tại.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select i from Invitation i where i.id = :id and i.inviteeEmail = :inviteeEmail")
	Optional<Invitation> findByIdAndInviteeEmailForUpdate(@Param("id") Long id,
			@Param("inviteeEmail") String inviteeEmail);

}
