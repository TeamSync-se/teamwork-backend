package com.teamwork.backend.meeting.port;

/**
 * Port tách phụ thuộc mềm sang phân hệ thông báo trong ứng dụng (#26).
 */
public interface MeetingNotificationPort {

	/**
	 * Gửi thông báo mời bình chọn ({@code MEETING_INVITED}) sau khi giao dịch tạo cuộc họp đã commit.
	 * <p>
	 * Lưu ý khi nối adapter thật của #26: vì {@link MeetingNotificationEventListener} gọi phương thức này ở pha
	 * {@code TransactionPhase.AFTER_COMMIT} (giao dịch cũ vẫn gắn với thread ở trạng thái đã commit), phía
	 * {@code NotificationService} hoặc adapter ghi bảng {@code notifications} cần chạy với
	 * {@code @Transactional(propagation = Propagation.REQUIRES_NEW)} để dữ liệu thông báo được commit xuống
	 * CSDL, đồng thời giữ listener ngoài giao dịch con để lỗi thông báo không làm hỏng thao tác tạo cuộc họp.
	 */
	void notifyMeetingInvited(MeetingInvitedEvent event);

	/**
	 * Gửi thông báo chốt lịch họp ({@code MEETING_CONFIRMED}) sau khi giao dịch chốt lịch đã commit.
	 * <p>
	 * Tương tự {@link #notifyMeetingInvited(MeetingInvitedEvent)}, khi nối adapter thật của #26 cần chạy thao tác
	 * ghi thông báo trong {@code @Transactional(propagation = Propagation.REQUIRES_NEW)} để dữ liệu thông báo được
	 * commit riêng, không làm hỏng thao tác chốt lịch nếu dịch vụ thông báo gặp lỗi.
	 */
	void notifyMeetingConfirmed(MeetingConfirmedEvent event);

}
