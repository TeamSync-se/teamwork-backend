package com.teamwork.backend.ai;

/**
 * Loại đối tượng gắn thread thảo luận (trường {@code targetType} trong {@code docs/api/ai.md}), khớp cột
 * {@code target_type} của bảng {@code thread_messages} (#24). Chỉ dùng với nguồn {@code THREAD}; với
 * {@code GROUP_CHAT} thì không được gửi.
 */
public enum SummaryTargetType {

	/** Thread của một tài nguyên. */
	RESOURCE,

	/** Thread của một nhiệm vụ. */
	TASK

}
