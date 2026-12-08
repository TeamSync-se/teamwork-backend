package com.teamwork.backend.group;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.teamwork.backend.group.dto.GroupMemberResponse;
import com.teamwork.backend.group.dto.GroupResponse;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Hai truy vấn tìm nhóm dưới đây đi từ dòng thành viên của người gọi, nên không bao giờ trả nhóm mà người gọi không
 * thuộc (QĐ02). Số thành viên được đếm ngay trong cùng câu truy vấn để danh sách không phát sinh N+1 truy vấn.
 * <p>
 * Hai truy vấn tiếp theo phục vụ kiểm tra quyền dùng chung ({@code common.access.GroupAccessService}, issue #12);
 * các truy vấn còn lại phục vụ xem danh sách, loại bỏ thành viên và đổi vai trò ({@code GroupMemberService}, issue
 * #14 và #15).
 */
public interface GroupMemberRepository extends JpaRepository<GroupMember, Long> {

	/** Các nhóm {@code userId} đang tham gia, nhóm tham gia gần nhất đứng đầu. */
	@Query("""
			select new com.teamwork.backend.group.dto.GroupResponse(g.id, g.name, g.description, m.role,
				(select count(other) from GroupMember other where other.group = g), g.createdAt)
			from GroupMember m join m.group g
			where m.user.id = :userId
			order by m.joinedAt desc, g.id desc
			""")
	List<GroupResponse> findGroupsOfUser(@Param("userId") Long userId);

	/**
	 * Nhóm {@code groupId} nếu {@code userId} là thành viên; rỗng nếu nhóm không tồn tại hoặc người đó không thuộc
	 * nhóm.
	 */
	@Query("""
			select new com.teamwork.backend.group.dto.GroupResponse(g.id, g.name, g.description, m.role,
				(select count(other) from GroupMember other where other.group = g), g.createdAt)
			from GroupMember m join m.group g
			where m.user.id = :userId and g.id = :groupId
			""")
	Optional<GroupResponse> findGroupOfUser(@Param("userId") Long userId, @Param("groupId") Long groupId);

	/**
	 * Vai trò của {@code userId} trong nhóm {@code groupId}; rỗng nếu nhóm không tồn tại hoặc người đó không thuộc
	 * nhóm.
	 */
	@Query("select m.role from GroupMember m where m.group.id = :groupId and m.user.id = :userId")
	Optional<GroupRole> findRole(@Param("groupId") Long groupId, @Param("userId") Long userId);

	/** Những id trong {@code userIds} hiện là thành viên của nhóm {@code groupId}. {@code userIds} không được rỗng. */
	@Query("select m.user.id from GroupMember m where m.group.id = :groupId and m.user.id in :userIds")
	List<Long> findMemberIds(@Param("groupId") Long groupId, @Param("userIds") Collection<Long> userIds);

	/**
	 * Thành viên của nhóm {@code groupId} (#14): Trưởng nhóm đứng đầu, sau đó theo thời điểm tham gia, người vào trước
	 * đứng trước. {@code joined_at} chỉ lưu đến giây, nên xếp thêm theo id dòng để thứ tự luôn cố định.
	 */
	@Query("""
			select new com.teamwork.backend.group.dto.GroupMemberResponse(u.id, u.fullName, u.email, m.role,
				m.joinedAt)
			from GroupMember m join m.user u
			where m.group.id = :groupId
			order by case when m.role = com.teamwork.backend.group.GroupRole.LEADER then 0 else 1 end,
				m.joinedAt asc, m.id asc
			""")
	List<GroupMemberResponse> findMembersOfGroup(@Param("groupId") Long groupId);

	/**
	 * Xóa dòng thành viên của {@code userId} trong nhóm {@code groupId}, chỉ khi người đó đang có vai trò
	 * {@code role} (#14).
	 *
	 * @return số dòng đã xóa: {@code 1}, hoặc {@code 0} khi người đó không còn trong nhóm hay có vai trò khác
	 */
	@Modifying
	@Query("delete from GroupMember m where m.group.id = :groupId and m.user.id = :userId and m.role = :role")
	int deleteMember(@Param("groupId") Long groupId, @Param("userId") Long userId, @Param("role") GroupRole role);

	/**
	 * Đổi vai trò của {@code userId} trong nhóm {@code groupId} từ {@code currentRole} sang {@code newRole}, chỉ khi
	 * người đó đang có đúng {@code currentRole} (#15).
	 * <p>
	 * Câu lệnh khóa dòng được sửa tới khi giao dịch kết thúc. Một giao dịch khác sửa cùng dòng phải chờ, rồi kiểm tra
	 * lại điều kiện {@code role} trên dữ liệu vừa commit; nhờ vậy hai yêu cầu chuyển quyền gửi cùng lúc không tạo ra
	 * hai Trưởng nhóm.
	 *
	 * @return số dòng đã sửa: {@code 1}, hoặc {@code 0} khi người đó không còn trong nhóm hay có vai trò khác
	 */
	@Modifying
	@Query("""
			update GroupMember m set m.role = :newRole
			where m.group.id = :groupId and m.user.id = :userId and m.role = :currentRole
			""")
	int updateRole(@Param("groupId") Long groupId, @Param("userId") Long userId,
			@Param("currentRole") GroupRole currentRole, @Param("newRole") GroupRole newRole);

}
