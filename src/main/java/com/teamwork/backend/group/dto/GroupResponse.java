package com.teamwork.backend.group.dto;

import java.time.Instant;

import com.teamwork.backend.group.GroupRole;

/**
 * Một nhóm nhìn từ phía người gọi, theo mục 1 của {@code docs/api/groups.md}. Dùng chung cho tạo nhóm, danh sách
 * nhóm, chi tiết nhóm và sửa nhóm.
 *
 * @param myRole vai trò của người gọi trong nhóm này
 * @param memberCount số thành viên hiện có của nhóm, kể cả người gọi
 */
public record GroupResponse(Long id, String name, String description, GroupRole myRole, long memberCount,
		Instant createdAt) {

}
