package com.teamwork.backend.group;

/**
 * Trạng thái của một lời mời vào nhóm, lưu ở cột {@code invitations.status} (PA03 mục 4.2.4) và trả cho frontend
 * đúng tên hằng.
 */
public enum InvitationStatus {

	/** Đang chờ người được mời phản hồi. Chỉ lời mời ở trạng thái này mới chấp nhận hoặc từ chối được. */
	PENDING,

	/** Người được mời đã chấp nhận và đã vào nhóm. */
	ACCEPTED,

	/** Người được mời đã từ chối. */
	DECLINED,

	/** Trưởng nhóm đã thu hồi lời mời. Chưa có thao tác nào tạo ra trạng thái này; thuộc #35. */
	REVOKED,

	/** Lời mời đã quá hạn xác nhận. Chưa có thao tác nào tạo ra trạng thái này; thuộc #35. */
	EXPIRED

}
