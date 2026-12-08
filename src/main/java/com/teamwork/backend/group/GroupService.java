package com.teamwork.backend.group;

import java.util.List;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.group.dto.CreateGroupRequest;
import com.teamwork.backend.group.dto.GroupResponse;
import com.teamwork.backend.group.dto.UpdateGroupRequest;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tạo nhóm, xem nhóm đã tham gia (FR-04, UC03) và sửa thông tin nhóm (FR-06, UC04 kịch bản 3c). Mọi {@code userId}
 * ở đây là id lấy từ token, không lấy từ dữ liệu frontend gửi lên.
 */
@Service
public class GroupService {

	private static final String GROUP_NOT_FOUND_MESSAGE = "Không tìm thấy nhóm";

	private final WorkGroupRepository workGroupRepository;

	private final GroupMemberRepository groupMemberRepository;

	private final UserRepository userRepository;

	private final GroupAccessService groupAccessService;

	public GroupService(WorkGroupRepository workGroupRepository, GroupMemberRepository groupMemberRepository,
			UserRepository userRepository, GroupAccessService groupAccessService) {
		this.workGroupRepository = workGroupRepository;
		this.groupMemberRepository = groupMemberRepository;
		this.userRepository = userRepository;
		this.groupAccessService = groupAccessService;
	}

	/**
	 * Tạo nhóm và gán người tạo làm Trưởng nhóm trong cùng một giao dịch (UC03 bước 5): nếu bước gán vai trò lỗi
	 * thì nhóm cũng không được lưu, nên không có nhóm nào thiếu Trưởng nhóm.
	 *
	 * @throws BusinessException với mã {@code UNAUTHORIZED} khi token còn hạn nhưng tài khoản không còn tồn tại,
	 * giống {@code GET /api/users/me}
	 */
	@Transactional
	public GroupResponse createGroup(Long userId, CreateGroupRequest request) {
		User creator = this.userRepository.findById(userId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
		WorkGroup group = this.workGroupRepository.save(new WorkGroup(request.name(), request.description()));
		this.groupMemberRepository.save(new GroupMember(group, creator, GroupRole.LEADER));
		return new GroupResponse(group.getId(), group.getName(), group.getDescription(), GroupRole.LEADER, 1,
				group.getCreatedAt());
	}

	/** Các nhóm người gọi đang tham gia (QĐ02); chưa tham gia nhóm nào thì trả danh sách rỗng. */
	@Transactional(readOnly = true)
	public List<GroupResponse> getMyGroups(Long userId) {
		return this.groupMemberRepository.findGroupsOfUser(userId);
	}

	/**
	 * Chi tiết một nhóm người gọi đang tham gia.
	 *
	 * @throws BusinessException với mã {@code NOT_FOUND} khi nhóm không tồn tại hoặc người gọi không thuộc nhóm;
	 * hai trường hợp trả cùng một lỗi để người ngoài không biết nhóm có tồn tại hay không (mục 6 của
	 * {@code docs/api/conventions.md})
	 */
	@Transactional(readOnly = true)
	public GroupResponse getGroup(Long userId, Long groupId) {
		return this.groupMemberRepository.findGroupOfUser(userId, groupId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, GROUP_NOT_FOUND_MESSAGE));
	}

	/**
	 * Trưởng nhóm sửa tên và mô tả nhóm; trường không gửi thì giữ nguyên.
	 *
	 * @return nhóm sau khi sửa, cùng dạng {@link #getGroup}
	 * @throws BusinessException với mã {@code NOT_FOUND} khi nhóm không tồn tại hoặc người gọi không thuộc nhóm;
	 * {@code FORBIDDEN} khi người gọi không phải Trưởng nhóm
	 */
	@Transactional
	public GroupResponse updateGroup(Long userId, Long groupId, UpdateGroupRequest request) {
		this.groupAccessService.requireRole(groupId, userId, GroupRole.LEADER);
		// Khóa dòng nhóm trước khi đọc: hai lần sửa cùng lúc chạy lần lượt, nên trường không gửi giữ giá trị mới nhất
		WorkGroup group = this.workGroupRepository.findByIdForUpdate(groupId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, GROUP_NOT_FOUND_MESSAGE));
		group.updateInfo(request.nameProvided() ? request.name() : group.getName(),
				request.descriptionProvided() ? request.description() : group.getDescription());
		// Ghi xuống CSDL trước khi đọc lại, để dữ liệu trả về là dữ liệu đã lưu
		this.workGroupRepository.flush();
		return getGroup(userId, groupId);
	}

}
