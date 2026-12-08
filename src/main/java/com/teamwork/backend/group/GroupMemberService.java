package com.teamwork.backend.group;

import java.util.List;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.group.dto.GroupMemberResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Xem danh sách, loại bỏ thành viên (FR-05, UC04 bước 2 và kịch bản 3b, issue #14) và đổi vai trò thành viên
 * (FR-06, UC04 kịch bản 3a, issue #15). Mọi {@code currentUserId} ở đây là id lấy từ token, không lấy từ dữ liệu
 * frontend gửi lên.
 * <p>
 * Loại bỏ thành viên là xóa dòng của người đó trong {@code group_members}. {@link GroupAccessService} đọc lại bảng
 * này ở mỗi request, nên người bị loại mất quyền truy cập nhóm ngay từ request tiếp theo. Nhiệm vụ và cuộc họp cũ
 * của họ tham chiếu tới {@code users}, không tới {@code group_members}, nên được giữ nguyên.
 * <p>
 * Mỗi nhóm có đúng một Trưởng nhóm. Đổi vai trò vì vậy chỉ có một tác dụng thật: Trưởng nhóm chuyển quyền cho một
 * thành viên, và chính họ thành thành viên thường.
 */
@Service
public class GroupMemberService {

	static final String MEMBER_NOT_FOUND_MESSAGE = "Không tìm thấy thành viên";

	private final GroupAccessService groupAccessService;

	private final GroupMemberRepository groupMemberRepository;

	public GroupMemberService(GroupAccessService groupAccessService, GroupMemberRepository groupMemberRepository) {
		this.groupAccessService = groupAccessService;
		this.groupMemberRepository = groupMemberRepository;
	}

	/**
	 * Danh sách thành viên của nhóm; mọi thành viên của nhóm đều xem được.
	 *
	 * @throws BusinessException với mã {@code NOT_FOUND} khi nhóm không tồn tại hoặc người gọi không thuộc nhóm
	 */
	@Transactional(readOnly = true)
	public List<GroupMemberResponse> getMembers(Long groupId, Long currentUserId) {
		this.groupAccessService.requireMember(groupId, currentUserId);
		return this.groupMemberRepository.findMembersOfGroup(groupId);
	}

	/**
	 * Trưởng nhóm loại bỏ một thành viên thường khỏi nhóm.
	 *
	 * @throws BusinessException với mã {@code NOT_FOUND} khi nhóm không tồn tại, người gọi không thuộc nhóm, hoặc
	 * {@code memberUserId} không phải thành viên hiện tại của nhóm; {@code FORBIDDEN} khi người gọi không phải
	 * Trưởng nhóm; {@code CANNOT_REMOVE_LEADER} khi người bị loại là Trưởng nhóm, kể cả chính người gọi
	 */
	@Transactional
	public void removeMember(Long groupId, Long memberUserId, Long currentUserId) {
		this.groupAccessService.requireRole(groupId, currentUserId, GroupRole.LEADER);
		GroupRole memberRole = this.groupMemberRepository.findRole(groupId, memberUserId)
			.orElseThrow(GroupMemberService::memberNotFound);
		if (memberRole == GroupRole.LEADER) {
			throw new BusinessException(GroupErrorCode.CANNOT_REMOVE_LEADER);
		}
		// Chỉ xóa khi người đó vẫn là thành viên thường. Nếu một request khác vừa loại người này, câu lệnh không xóa
		// dòng nào và trả 404 như khi người đó không thuộc nhóm, thay vì để lỗi thành 500.
		if (this.groupMemberRepository.deleteMember(groupId, memberUserId, GroupRole.MEMBER) == 0) {
			throw memberNotFound();
		}
	}

	/**
	 * Trưởng nhóm đặt vai trò {@code newRole} cho thành viên {@code memberUserId}.
	 * <ul>
	 * <li>Vai trò trùng vai trò hiện tại: không đổi gì.</li>
	 * <li>Đặt {@code LEADER} cho một thành viên thường: chuyển quyền. Người đó thành Trưởng nhóm, người gọi thành
	 * thành viên thường, trong cùng giao dịch.</li>
	 * <li>Đặt {@code MEMBER} cho Trưởng nhóm, tức chính người gọi: bị chặn, vì nhóm sẽ không còn Trưởng nhóm.</li>
	 * </ul>
	 *
	 * @return danh sách thành viên sau khi đổi, cùng dạng {@link #getMembers}
	 * @throws BusinessException với mã {@code NOT_FOUND} khi nhóm không tồn tại, người gọi không thuộc nhóm, hoặc
	 * {@code memberUserId} không phải thành viên hiện tại; {@code FORBIDDEN} khi người gọi không phải Trưởng nhóm,
	 * kể cả khi vừa mất quyền do một yêu cầu chuyển quyền khác chạy cùng lúc; {@code CANNOT_DEMOTE_LEADER} khi hạ
	 * vai trò Trưởng nhóm
	 */
	@Transactional
	public List<GroupMemberResponse> changeRole(Long groupId, Long memberUserId, GroupRole newRole,
			Long currentUserId) {
		this.groupAccessService.requireRole(groupId, currentUserId, GroupRole.LEADER);
		GroupRole memberRole = this.groupMemberRepository.findRole(groupId, memberUserId)
			.orElseThrow(GroupMemberService::memberNotFound);
		if (memberRole == newRole) {
			return this.groupMemberRepository.findMembersOfGroup(groupId);
		}
		if (memberRole == GroupRole.LEADER) {
			throw new BusinessException(GroupErrorCode.CANNOT_DEMOTE_LEADER);
		}
		// Hạ người gọi trước. Nếu một yêu cầu chuyển quyền khác vừa chạy, câu lệnh chờ nó commit rồi thấy người gọi
		// đã là thành viên thường, không sửa dòng nào: trả 403 như mọi thành viên thường.
		if (this.groupMemberRepository.updateRole(groupId, currentUserId, GroupRole.LEADER, GroupRole.MEMBER) == 0) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN, GroupAccessService.LEADER_REQUIRED_MESSAGE);
		}
		// Người được chọn vừa bị loại khỏi nhóm: ném lỗi để hoàn tác cả bước hạ người gọi ở trên.
		if (this.groupMemberRepository.updateRole(groupId, memberUserId, GroupRole.MEMBER, GroupRole.LEADER) == 0) {
			throw memberNotFound();
		}
		return this.groupMemberRepository.findMembersOfGroup(groupId);
	}

	private static BusinessException memberNotFound() {
		return new BusinessException(CommonErrorCode.NOT_FOUND, MEMBER_NOT_FOUND_MESSAGE);
	}

}
