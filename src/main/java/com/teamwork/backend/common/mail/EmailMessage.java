package com.teamwork.backend.common.mail;

/**
 * Một email văn bản thuần gửi tới đúng một người nhận.
 *
 * @param to địa chỉ người nhận
 * @param subject tiêu đề; ký tự điều khiển (xuống dòng, tab) được đổi thành khoảng trắng, vì tiêu đề chứa tên do
 * người dùng nhập và xuống dòng trong tiêu đề có thể chèn thêm header vào email
 * @param body nội dung
 */
public record EmailMessage(String to, String subject, String body) {

	public EmailMessage {
		subject = subject.replaceAll("\\p{Cntrl}+", " ");
	}

}
