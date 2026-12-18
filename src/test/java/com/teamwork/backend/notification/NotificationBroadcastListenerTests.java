package com.teamwork.backend.notification;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;

import com.teamwork.backend.common.access.GroupAccessService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

@ExtendWith(MockitoExtension.class)
class NotificationBroadcastListenerTests {

	@Mock
	private SimpMessagingTemplate messaging;

	@Mock
	private GroupAccessService access;

	@InjectMocks
	private NotificationBroadcastListener listener;

	private final Notification notification = new Notification(1L, 2L, 3L, NotificationType.TASK_ASSIGNED,
			NotificationTargetType.TASK, 4L, "Bạn được giao nhiệm vụ", false, null, Instant.EPOCH);

	@Test
	void recipientRemovedAfterSavingButBeforeBroadcastReceivesNothing() {
		when(this.access.isMember(3L, 2L)).thenReturn(false);
		this.listener.onNotificationCreated(new NotificationCreatedEvent(this.notification));
		verifyNoInteractions(this.messaging);
	}

	@Test
	void currentMemberReceivesOnlyPublicResponseOnTheirPrivateChannel() {
		when(this.access.isMember(3L, 2L)).thenReturn(true);
		this.listener.onNotificationCreated(new NotificationCreatedEvent(this.notification));
		verify(this.messaging).convertAndSendToUser("2", "/queue/notifications", this.notification.toResponse());
	}

	@Test
	void failureCheckingMembershipDoesNotEscapeAfterCommit() {
		doThrow(new IllegalStateException("CSDL tạm thời không truy cập được")).when(this.access).isMember(3L, 2L);
		assertThatCode(() -> this.listener.onNotificationCreated(new NotificationCreatedEvent(this.notification)))
			.doesNotThrowAnyException();
		verifyNoInteractions(this.messaging);
	}
}
