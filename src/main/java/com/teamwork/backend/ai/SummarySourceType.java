package com.teamwork.backend.ai;

/**
 * Nguồn trao đổi cần tóm tắt (trường {@code sourceType} trong {@code docs/api/ai.md}).
 * <p>
 * TODO(#24): thêm {@code THREAD} (luồng thảo luận gắn với tài nguyên hoặc nhiệm vụ) khi #24 merge; trước đó
 * {@code "THREAD"} là giá trị ngoài danh sách và nhận {@code 400 BAD_REQUEST}.
 */
public enum SummarySourceType {

	/** Kênh tin nhắn chung của nhóm (#16). */
	GROUP_CHAT

}
