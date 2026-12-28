package com.teamwork.backend.group;

import com.teamwork.backend.common.error.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Mã lỗi riêng của phân hệ nhóm, khớp bảng lỗi trong {@code docs/api/groups.md}. Đổi tên hay xóa mã ở đây là đổi
 * hợp đồng: phải sửa tài liệu trước.
 */
public enum GroupErrorCode implements ErrorCode {

	/** Người được mời, hoặc người chấp nhận lời mời, đã là thành viên của nhóm (#13). */
	ALREADY_MEMBER(HttpStatus.CONFLICT, "Người này đã là thành viên của nhóm"),

	/** Email đang có một lời mời chờ xác nhận trong nhóm (#13). */
	INVITATION_ALREADY_PENDING(HttpStatus.CONFLICT, "Người này đang có lời mời chờ xác nhận trong nhóm"),

	/** Lời mời đã được chấp nhận, từ chối hoặc thu hồi, nên không phản hồi hay thu hồi được nữa (#13, #35). */
	INVITATION_NOT_PENDING(HttpStatus.CONFLICT, "Lời mời đã được xử lý hoặc đã bị thu hồi"),

	/** Lời mời đã quá hạn xác nhận (#35, UC05 kịch bản 2a). */
	INVITATION_EXPIRED(HttpStatus.CONFLICT, "Lời mời đã hết hạn"),

	/**
	 * Loại bỏ người có vai trò Trưởng nhóm, kể cả Trưởng nhóm tự loại chính mình (#14), để nhóm luôn còn Trưởng
	 * nhóm.
	 */
	CANNOT_REMOVE_LEADER(HttpStatus.CONFLICT, "Không thể loại bỏ Trưởng nhóm khỏi nhóm"),

	/**
	 * Đặt vai trò {@code MEMBER} cho Trưởng nhóm (#15). Nhóm luôn có đúng một Trưởng nhóm, nên chỉ đổi được bằng
	 * cách chuyển quyền cho một thành viên khác.
	 */
	CANNOT_DEMOTE_LEADER(HttpStatus.CONFLICT,
			"Trưởng nhóm không thể tự hạ quyền. Hãy chuyển quyền Trưởng nhóm cho một thành viên khác");

	private final HttpStatus status;

	private final String defaultMessage;

	GroupErrorCode(HttpStatus status, String defaultMessage) {
		this.status = status;
		this.defaultMessage = defaultMessage;
	}

	@Override
	public String code() {
		return name();
	}

	@Override
	public HttpStatus status() {
		return this.status;
	}

	@Override
	public String defaultMessage() {
		return this.defaultMessage;
	}

}
