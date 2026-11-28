package com.teamwork.backend.meeting.port;

import java.util.Collection;
import java.util.Set;

import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

/**
 * Bean dự phòng dùng trong lúc chờ issue #11 và #12 merge vào {@code main}, giúp Spring context khởi động bình
 * thường. Tự động nhường chỗ khi có adapter thật của #11/#12.
 */
@Component
@Fallback
public class FallbackMeetingGroupAccessAdapter implements MeetingGroupAccessPort {

	@Override
	public GroupMemberAccess requireMember(Long groupId, Long userId) {
		throw new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhóm");
	}

	@Override
	public Set<Long> filterActiveMemberIds(Long groupId, Collection<Long> userIds) {
		return Set.of();
	}

}
