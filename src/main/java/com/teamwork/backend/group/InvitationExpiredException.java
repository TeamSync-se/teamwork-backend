package com.teamwork.backend.group;

import com.teamwork.backend.common.error.BusinessException;

/**
 * Lời mời đã quá hạn xác nhận (#35), trả {@code 409} với mã {@link GroupErrorCode#INVITATION_EXPIRED}.
 * <p>
 * Tách thành lớp riêng để service khai báo {@code noRollbackFor}: trước khi ném lỗi này, service đã đổi lời mời
 * sang {@code EXPIRED}, và thay đổi đó phải được lưu dù request trả lỗi.
 */
public class InvitationExpiredException extends BusinessException {

	public InvitationExpiredException() {
		super(GroupErrorCode.INVITATION_EXPIRED);
	}

}
