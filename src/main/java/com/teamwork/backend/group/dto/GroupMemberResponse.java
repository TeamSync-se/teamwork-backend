package com.teamwork.backend.group.dto;

import java.time.Instant;

import com.teamwork.backend.group.GroupRole;

/**
 * Một thành viên trong danh sách thành viên nhóm, theo mục 5 của {@code docs/api/groups.md} (#14, màn hình 2.7).
 * Đổi vai trò (#15, màn hình 2.6) cũng trả danh sách theo dạng này.
 *
 * @param userId id tài khoản của thành viên, dùng làm {@code {userId}} khi loại bỏ hoặc đổi vai trò
 * @param role vai trò của thành viên này trong nhóm, không phải vai trò của người gọi
 * @param joinedAt thời điểm vào nhóm
 */
public record GroupMemberResponse(Long userId, String fullName, String email, GroupRole role, Instant joinedAt) {

}
