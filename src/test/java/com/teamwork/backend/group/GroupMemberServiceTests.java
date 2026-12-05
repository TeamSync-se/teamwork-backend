package com.teamwork.backend.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.Optional;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import org.junit.jupiter.api.Test;

/**
 * Trường hợp khó tạo lại qua HTTP: hai request cùng loại một người. Request đến sau vẫn thấy người đó là thành viên,
 * nhưng câu lệnh xóa không còn dòng nào để xóa.
 */
class GroupMemberServiceTests {

	private static final long GROUP_ID = 1L;

	private static final long LEADER_ID = 10L;

	private static final long MEMBER_ID = 20L;

	private final GroupMemberRepository groupMemberRepository = mock(GroupMemberRepository.class);

	private final GroupMemberService groupMemberService = new GroupMemberService(
			new GroupAccessService(this.groupMemberRepository), this.groupMemberRepository);

	@Test
	void memberAlreadyRemovedByConcurrentRequestReturns404() {
		given(this.groupMemberRepository.findRole(GROUP_ID, LEADER_ID)).willReturn(Optional.of(GroupRole.LEADER));
		given(this.groupMemberRepository.findRole(GROUP_ID, MEMBER_ID)).willReturn(Optional.of(GroupRole.MEMBER));
		given(this.groupMemberRepository.deleteMember(GROUP_ID, MEMBER_ID, GroupRole.MEMBER)).willReturn(0);

		assertThatThrownBy(() -> this.groupMemberService.removeMember(GROUP_ID, MEMBER_ID, LEADER_ID))
			.isInstanceOfSatisfying(BusinessException.class, exception -> {
				assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND);
				assertThat(exception.getMessage()).isEqualTo("Không tìm thấy thành viên");
			});
	}

}
