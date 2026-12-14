package com.teamwork.backend.common.access;

import java.util.Collection;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import org.springframework.stereotype.Service;

/**
 * Kiểm tra quyền theo nhóm dùng chung cho mọi API dưới {@code /api/groups/{groupId}/...} (issue #12, NFR-01, NFR-02,
 * QĐ03, QĐ04). Cách dùng ở {@code docs/kiem-tra-quyen-nhom.md}.
 * <p>
 * Mỗi lần gọi đều đọc bảng {@code group_members}, không lưu tạm và không nhận vai trò từ dữ liệu frontend gửi lên,
 * nên người vừa bị loại khỏi nhóm hay vừa đổi vai trò bị chặn ngay từ request tiếp theo. {@code userId} truyền vào
 * phải là id lấy từ token ({@code @CurrentUserId}).
 */
@Service
public class GroupAccessService {

	public static final String GROUP_NOT_FOUND_MESSAGE = "Không tìm thấy nhóm";

	/** Thông điệp lỗi {@code 403} khi thiếu quyền Trưởng nhóm; dùng lại khi service tự phát hiện điều này. */
	public static final String LEADER_REQUIRED_MESSAGE = "Chỉ Trưởng nhóm được thực hiện thao tác này";

	private final GroupMemberRepository groupMemberRepository;

	public GroupAccessService(GroupMemberRepository groupMemberRepository) {
		this.groupMemberRepository = groupMemberRepository;
	}

	/**
	 * Bảo đảm {@code userId} là thành viên của nhóm {@code groupId}, với bất kỳ vai trò nào.
	 *
	 * @return tư cách thành viên kèm vai trò hiện tại
	 * @throws BusinessException với mã {@code NOT_FOUND} khi nhóm không tồn tại hoặc người đó không thuộc nhóm; hai
	 * trường hợp trả cùng một lỗi để người ngoài không dò được nhóm nào có tồn tại (mục 6 của
	 * {@code docs/api/conventions.md})
	 */
	public GroupMembership requireMember(Long groupId, Long userId) {
		GroupRole role = this.groupMemberRepository.findRole(groupId, userId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, GROUP_NOT_FOUND_MESSAGE));
		return new GroupMembership(groupId, userId, role);
	}

	/**
	 * Kiểm tra nhanh {@code userId} có đang là thành viên của nhóm {@code groupId} hay không, không ném lỗi.
	 * <p>
	 * Chỉ dùng cho kênh realtime (ví dụ kiểm tra lại quyền trước khi đẩy khung {@code MESSAGE}); các API REST vẫn
	 * phải dùng {@link #requireMember} hoặc {@link #requireRole} để trả {@code 404}/{@code 403} thống nhất.
	 *
	 * @return {@code true} nếu cả hai id khác {@code null} và người dùng hiện là thành viên của nhóm; ngược lại
	 * {@code false}
	 */
	public boolean isMember(Long groupId, Long userId) {
		if (groupId == null || userId == null) {
			return false;
		}
		return this.groupMemberRepository.findRole(groupId, userId).isPresent();
	}

	/**
	 * Bảo đảm {@code userId} là thành viên của nhóm {@code groupId} và có vai trò ít nhất là {@code minimumRole}.
	 * Kiểm tra thành viên trước, nên người ngoài nhóm luôn nhận {@code 404}, không bao giờ nhận {@code 403}.
	 *
	 * @return tư cách thành viên kèm vai trò hiện tại
	 * @throws BusinessException với mã {@code NOT_FOUND} như {@link #requireMember}; với mã {@code FORBIDDEN} khi
	 * người đó thuộc nhóm nhưng vai trò không đủ
	 */
	public GroupMembership requireRole(Long groupId, Long userId, GroupRole minimumRole) {
		Objects.requireNonNull(minimumRole, "minimumRole");
		GroupMembership membership = requireMember(groupId, userId);
		if (!membership.role().isAtLeast(minimumRole)) {
			// Nhóm chỉ có hai vai trò và mọi thành viên đều đạt mức MEMBER, nên chỉ thiếu quyền khi cần LEADER.
			throw new BusinessException(CommonErrorCode.FORBIDDEN, LEADER_REQUIRED_MESSAGE);
		}
		return membership;
	}

	/**
	 * Những id trong {@code userIds} hiện là thành viên của nhóm {@code groupId}, với bất kỳ vai trò nào. Id không
	 * tồn tại, id của người ngoài nhóm và phần tử {@code null} đều bị bỏ qua; id lặp lại chỉ tính một lần.
	 * <p>
	 * Dùng để kiểm tra danh sách id frontend gửi lên (người được mời họp, người được giao việc): kết quả ít phần tử
	 * hơn số id riêng biệt đã gửi nghĩa là có id không hợp lệ. Hàm này không kiểm tra quyền của người gọi; gọi
	 * {@link #requireMember} hoặc {@link #requireRole} trước.
	 *
	 * @param userIds danh sách id cần lọc, không được {@code null}
	 * @return tập id là thành viên, không sửa được; rỗng khi {@code userIds} rỗng
	 */
	public Set<Long> filterMemberIds(Long groupId, Collection<Long> userIds) {
		Set<Long> distinctIds = userIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
		if (distinctIds.isEmpty()) {
			return Set.of();
		}
		return Set.copyOf(this.groupMemberRepository.findMemberIds(groupId, distinctIds));
	}

}
