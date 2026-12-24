package com.teamwork.backend.group;

import java.util.Optional;

import com.teamwork.backend.common.mail.EmailMessage;
import com.teamwork.backend.config.MailProperties;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Soạn email mời vào nhóm. */
@Component
public class InvitationEmailComposer {

	private final InvitationRepository invitationRepository;

	private final MailProperties mail;

	public InvitationEmailComposer(InvitationRepository invitationRepository, MailProperties mail) {
		this.invitationRepository = invitationRepository;
		this.mail = mail;
	}

	/** @return rỗng khi lời mời không còn tồn tại */
	@Transactional(readOnly = true)
	public Optional<EmailMessage> compose(Long invitationId) {
		return this.invitationRepository.findById(invitationId).map(this::toEmail);
	}

	private EmailMessage toEmail(Invitation invitation) {
		String groupName = invitation.getGroup().getName();
		String body = """
				Xin chào,

				%s mời bạn tham gia nhóm “%s” trên TeamSync.

				Xem và trả lời lời mời: %s/invitations
				""".formatted(invitation.getInviter().getFullName(), groupName, this.mail.frontendUrl());
		return new EmailMessage(invitation.getInviteeEmail(), "[TeamSync] Lời mời tham gia nhóm “" + groupName + "”",
				body);
	}

}
