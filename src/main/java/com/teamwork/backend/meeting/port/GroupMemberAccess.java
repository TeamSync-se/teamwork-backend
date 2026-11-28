package com.teamwork.backend.meeting.port;

/**
 * Kết quả kiểm tra tư cách thành viên và vai trò của người dùng trong một nhóm.
 */
public record GroupMemberAccess(Long groupId, Long userId, boolean isLeader) {

}
