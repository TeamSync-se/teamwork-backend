package com.teamwork.backend.ai;

/**
 * Nguồn trao đổi cần tóm tắt (trường {@code sourceType} trong {@code docs/api/ai.md}).
 */
public enum SummarySourceType {

	/** Kênh tin nhắn chung của nhóm (#16). */
	GROUP_CHAT,

	/** Thread thảo luận của một tài nguyên hoặc nhiệm vụ (#24), chọn bằng {@code targetType} và {@code targetId}. */
	THREAD

}
