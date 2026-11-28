package com.teamwork.backend.meeting.port;

import java.util.Collection;
import java.util.Set;

/**
 * Port tách phụ thuộc sang phân hệ quản lý nhóm (#11) và kiểm tra quyền nhóm (#12).
 * <p>
 * Khi #11 và #12 được merge vào {@code main}, chỉ cần bổ sung một adapter {@code @Component} gọi trực tiếp cơ
 * chế kiểm tra quyền nhóm chung và kho thành viên nhóm mà không phải sửa {@code MeetingService}.
 */
public interface MeetingGroupAccessPort {

	/**
	 * Kiểm tra {@code userId} hiện có là thành viên của nhóm {@code groupId} hay không và trả về vai trò.
	 *
	 * @throws com.teamwork.backend.common.error.BusinessException với mã {@code CommonErrorCode.NOT_FOUND} nếu
	 * nhóm không tồn tại hoặc người dùng không thuộc nhóm
	 */
	GroupMemberAccess requireMember(Long groupId, Long userId);

	/**
	 * Lọc trong {@code userIds} những người hiện còn là thành viên của nhóm {@code groupId}.
	 */
	Set<Long> filterActiveMemberIds(Long groupId, Collection<Long> userIds);

}
