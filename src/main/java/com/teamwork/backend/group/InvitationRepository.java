package com.teamwork.backend.group;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Lời mời vào nhóm (#13, #35). Mọi tham số email phải đã được chuẩn hóa về chữ thường, vì CSDL so sánh có phân biệt hoa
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

	/**
	 * Lời mời đang chờ của nhóm, lời mời gửi gần nhất đứng đầu, kèm người gửi (#35). Gọi
	 * {@link #expirePendingOfGroup} trước để danh sách không có lời mời đã quá hạn.
	 */
	@Query("""
			select i from Invitation i join fetch i.inviter
			where i.group.id = :groupId and i.status = com.teamwork.backend.group.InvitationStatus.PENDING
			order by i.createdAt desc, i.id desc
			""")
	List<Invitation> findPendingByGroupId(@Param("groupId") Long groupId);

	/**
	 * Tìm và khóa dòng lời mời theo cặp id và nhóm, như {@link #findByIdAndInviteeEmailForUpdate}: thu hồi và chấp
	 * nhận cùng một lời mời chạy lần lượt (#35). Lời mời của nhóm khác trả rỗng.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select i from Invitation i where i.id = :id and i.group.id = :groupId")
	Optional<Invitation> findByIdAndGroupIdForUpdate(@Param("id") Long id, @Param("groupId") Long groupId);

	/**
	 * Đổi các lời mời {@code PENDING} gửi tới {@code inviteeEmail} đã tới hạn ({@code expires_at <= now}) sang
	 * {@code EXPIRED} (PA03 mục 4.2.4: đổi khi đọc tới).
	 *
	 * @return số lời mời vừa đổi
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update Invitation i set i.status = com.teamwork.backend.group.InvitationStatus.EXPIRED
			where i.inviteeEmail = :inviteeEmail and i.status = com.teamwork.backend.group.InvitationStatus.PENDING
			and i.expiresAt <= :now
			""")
	int expirePendingOfInvitee(@Param("inviteeEmail") String inviteeEmail, @Param("now") Instant now);

	/** Như {@link #expirePendingOfInvitee}, cho mọi lời mời đang chờ của nhóm {@code groupId}. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update Invitation i set i.status = com.teamwork.backend.group.InvitationStatus.EXPIRED
			where i.group.id = :groupId and i.status = com.teamwork.backend.group.InvitationStatus.PENDING
			and i.expiresAt <= :now
			""")
	int expirePendingOfGroup(@Param("groupId") Long groupId, @Param("now") Instant now);

	/**
	 * Như {@link #expirePendingOfInvitee}, chỉ cho lời mời của {@code inviteeEmail} trong nhóm {@code groupId}: gọi
	 * trước khi mời lại, để lời mời cũ đã quá hạn không vướng chỉ mục duy nhất một phần.
	 */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			update Invitation i set i.status = com.teamwork.backend.group.InvitationStatus.EXPIRED
			where i.group.id = :groupId and i.inviteeEmail = :inviteeEmail
			and i.status = com.teamwork.backend.group.InvitationStatus.PENDING and i.expiresAt <= :now
			""")
	int expirePendingOfInviteeInGroup(@Param("groupId") Long groupId, @Param("inviteeEmail") String inviteeEmail,
			@Param("now") Instant now);

}
