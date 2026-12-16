package com.teamwork.backend.config.websocket;

import java.util.regex.Pattern;

/**
 * Danh sách trắng các đích STOMP hợp lệ (hợp đồng issue #17, #24).
 * <p>
 * Phải so khớp toàn phần bằng regex để chặn ký tự đại diện ({@code *}, {@code **}, {@code {id}}): simple broker của
 * Spring coi đích chứa ký tự đại diện là mẫu, nên nếu cho đăng ký sẽ đẩy tin của mọi nhóm khớp mẫu cho người đó.
 */
public final class StompDestinations {

	/** Kênh nhận tin nhắn mới của một nhóm; nhóm chỉ nhận id số dương tối đa 18 chữ số (vừa kiểu {@code Long}). */
	public static final Pattern GROUP_MESSAGES = Pattern.compile("^/topic/groups/(\\d{1,18})/messages$");

	/** Kênh nhận phản hồi thread mới của một nhóm; dùng chung cho mọi thread trong nhóm. */
	public static final Pattern GROUP_THREAD_MESSAGES = Pattern
		.compile("^/topic/groups/(\\d{1,18})/thread-messages$");

	/** Kênh thông báo cá nhân theo người dùng (dành cho #26); chỉ cho tên hàng đợi chữ thường, số và gạch ngang. */
	public static final Pattern USER_QUEUE = Pattern.compile("^/user/queue/[a-z][a-z0-9-]*$");

	/** Tiền tố mọi kênh thuộc một nhóm, dùng ở chiều outbound để kiểm tra lại tư cách thành viên trước khi đẩy tin. */
	public static final Pattern GROUP_TOPIC_PREFIX = Pattern.compile("^/topic/groups/(\\d{1,18})/");

	private StompDestinations() {
	}

	/** Trả về đích STOMP nhận tin nhắn mới của nhóm {@code groupId}. */
	public static String groupMessages(long groupId) {
		return "/topic/groups/" + groupId + "/messages";
	}

	/** Trả về đích STOMP nhận phản hồi thread mới của nhóm {@code groupId}. */
	public static String groupThreadMessages(long groupId) {
		return "/topic/groups/" + groupId + "/thread-messages";
	}

}
