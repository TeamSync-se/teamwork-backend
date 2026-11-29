package com.teamwork.backend.group;

import java.util.List;
import java.util.Optional;

import com.teamwork.backend.group.dto.GroupResponse;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Hai truy vấn dưới đây đi từ dòng thành viên của người gọi, nên không bao giờ trả nhóm mà người gọi không thuộc
 * (QĐ02). Số thành viên được đếm ngay trong cùng câu truy vấn để danh sách không phát sinh N+1 truy vấn.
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

}
