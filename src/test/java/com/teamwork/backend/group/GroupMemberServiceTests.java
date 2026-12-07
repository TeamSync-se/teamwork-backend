package com.teamwork.backend.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.Optional;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import org.junit.jupiter.api.Test;

/**
 * Trường hợp khó tạo lại qua HTTP: hai request chạy cùng lúc. Request đến sau đã qua bước kiểm tra, nhưng câu lệnh
 * xóa hay đổi vai trò không còn dòng nào khớp điều kiện.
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

	/**
	 * Một yêu cầu chuyển quyền khác vừa chạy xong: người gọi đã là thành viên thường nên câu lệnh hạ quyền không sửa
	 * dòng nào. Trả 403 và không nâng ai lên Trưởng nhóm.
	 */
	@Test
	void callerDemotedByConcurrentTransferGets403() {
		given(this.groupMemberRepository.findRole(GROUP_ID, LEADER_ID)).willReturn(Optional.of(GroupRole.LEADER));
		given(this.groupMemberRepository.findRole(GROUP_ID, MEMBER_ID)).willReturn(Optional.of(GroupRole.MEMBER));
		given(this.groupMemberRepository.updateRole(GROUP_ID, LEADER_ID, GroupRole.LEADER, GroupRole.MEMBER))
			.willReturn(0);

		assertThatThrownBy(() -> this.groupMemberService.changeRole(GROUP_ID, MEMBER_ID, GroupRole.LEADER, LEADER_ID))
			.isInstanceOfSatisfying(BusinessException.class, exception -> {
				assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.FORBIDDEN);
				assertThat(exception.getMessage()).isEqualTo(GroupAccessService.LEADER_REQUIRED_MESSAGE);
			});
		verify(this.groupMemberRepository, never()).updateRole(GROUP_ID, MEMBER_ID, GroupRole.MEMBER,
				GroupRole.LEADER);
	}

	/**
	 * Người được chọn vừa bị loại khỏi nhóm: câu lệnh nâng quyền không sửa dòng nào. Trả 404; lỗi ném ra làm Spring
	 * hoàn tác bước hạ quyền người gọi (kiểm tra trên CSDL thật ở {@code GroupRoleTransferConcurrencyTests}).
	 */
	@Test
	void targetRemovedByConcurrentRequestReturns404() {
		given(this.groupMemberRepository.findRole(GROUP_ID, LEADER_ID)).willReturn(Optional.of(GroupRole.LEADER));
		given(this.groupMemberRepository.findRole(GROUP_ID, MEMBER_ID)).willReturn(Optional.of(GroupRole.MEMBER));
		given(this.groupMemberRepository.updateRole(GROUP_ID, LEADER_ID, GroupRole.LEADER, GroupRole.MEMBER))
			.willReturn(1);
		given(this.groupMemberRepository.updateRole(GROUP_ID, MEMBER_ID, GroupRole.MEMBER, GroupRole.LEADER))
			.willReturn(0);

		assertThatThrownBy(() -> this.groupMemberService.changeRole(GROUP_ID, MEMBER_ID, GroupRole.LEADER, LEADER_ID))
			.isInstanceOfSatisfying(BusinessException.class, exception -> {
				assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND);
				assertThat(exception.getMessage()).isEqualTo("Không tìm thấy thành viên");
			});
		verify(this.groupMemberRepository, never()).findMembersOfGroup(anyLong());
	}

}
