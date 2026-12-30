package com.teamwork.backend.auth.dto;

/** Request có mật khẩu và mật khẩu xác nhận, để {@link PasswordsMatch} dùng chung dù tên trường mật khẩu khác nhau. */
interface PasswordConfirmation {

	/** Mật khẩu người dùng muốn đặt. */
	String chosenPassword();

	String confirmPassword();

}
