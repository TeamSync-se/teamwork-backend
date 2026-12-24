package com.teamwork.backend.group;

import com.teamwork.backend.common.mail.EmailService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Gửi email mời vào nhóm sau khi lời mời đã commit (#34, UC04 bước 6). */
@Component
public class InvitationEmailListener {

	private static final String EVENT_TYPE = "GROUP_INVITATION";

	private final EmailService emailService;

	private final InvitationEmailComposer composer;

	public InvitationEmailListener(EmailService emailService, InvitationEmailComposer composer) {
		this.emailService = emailService;
		this.composer = composer;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onInvitationCreated(InvitationCreatedEvent event) {
		this.emailService.sendLater(EVENT_TYPE, event.invitationId(), event.inviteeId(),
				() -> this.composer.compose(event.invitationId()));
	}

}
