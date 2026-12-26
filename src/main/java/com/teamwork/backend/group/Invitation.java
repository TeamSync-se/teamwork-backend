package com.teamwork.backend.group;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import com.teamwork.backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Lời mời vào nhóm, ánh xạ bảng {@code invitations} (PA03 mục 4.2.4, issue #13).
 * <p>
 * Người được mời được xác định bằng email ({@code inviteeEmail}, luôn ở dạng chữ thường như {@code users.email}),
 * không phải bằng id tài khoản, để sau này mời được cả người chưa có tài khoản (#34). CSDL chặn một email có hai lời
 * mời {@link InvitationStatus#PENDING} trong cùng một nhóm (chỉ mục {@value #PENDING_UNIQUE_INDEX}).
 * <p>
 * Lời mời {@code PENDING} đã tới {@code expiresAt} được coi là hết hạn dù cột {@code status} chưa đổi; backend đổi
 * sang {@link InvitationStatus#EXPIRED} khi đọc tới (PA03 mục 4.2.4, issue #35).
 */
@Entity
@Table(name = "invitations")
public class Invitation {

	/** Tên chỉ mục duy nhất một phần trong migration {@code V202612061150__create_invitations.sql}. */
	public static final String PENDING_UNIQUE_INDEX = "invitations_group_invitee_pending_key";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "group_id", nullable = false, updatable = false)
	private WorkGroup group;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "inviter_id", nullable = false, updatable = false)
	private User inviter;

	@Column(name = "invitee_email", nullable = false, updatable = false)
	private String inviteeEmail;

	/** Vai trò được cấp khi người nhận chấp nhận. Issue #13 luôn mời với vai trò {@code MEMBER}. */
	@Enumerated(EnumType.STRING)
	@Column(name = "role", nullable = false, length = 20, updatable = false)
	private GroupRole role;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private InvitationStatus status;

	/** Thời điểm gửi lời mời. */
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** Hạn xác nhận (#35): từ thời điểm này lời mời hết hạn. */
	@Column(name = "expires_at", nullable = false, updatable = false)
	private Instant expiresAt;

	protected Invitation() {
	}

	/**
	 * Lời mời mới ở trạng thái {@link InvitationStatus#PENDING}, cho vai trò {@link GroupRole#MEMBER}.
	 *
	 * @param inviteeEmail email người được mời, đã bỏ khoảng trắng và chuyển về chữ thường
	 * @param sentAt thời điểm gửi; phần lẻ của giây bị bỏ để giá trị trả về ngay sau khi tạo giống hệt giá trị đọc
	 * lại từ CSDL
	 * @param ttl thời hạn tính từ {@code sentAt}, phải dương
	 */
	public Invitation(WorkGroup group, User inviter, String inviteeEmail, Instant sentAt, Duration ttl) {
		this.group = group;
		this.inviter = inviter;
		this.inviteeEmail = inviteeEmail;
		this.role = GroupRole.MEMBER;
		this.status = InvitationStatus.PENDING;
		this.createdAt = sentAt.truncatedTo(ChronoUnit.SECONDS);
		this.expiresAt = this.createdAt.plus(ttl);
	}

	public boolean isPending() {
		return this.status == InvitationStatus.PENDING;
	}

	/** Lời mời đang chờ nhưng đã tới hạn xác nhận; đúng lúc {@code now = expiresAt} đã tính là hết hạn. */
	public boolean isExpiredAt(Instant now) {
		return isPending() && !now.isBefore(this.expiresAt);
	}

	/** Chuyển sang {@link InvitationStatus#REVOKED}. Người gọi phải đã kiểm tra lời mời còn đang chờ. */
	public void revoke() {
		leavePending(InvitationStatus.REVOKED);
	}

	/** Chuyển sang {@link InvitationStatus#EXPIRED}. Người gọi phải đã kiểm tra lời mời đã hết hạn. */
	public void expire() {
		leavePending(InvitationStatus.EXPIRED);
	}

	/** Chuyển sang {@link InvitationStatus#ACCEPTED}. Người gọi phải đã kiểm tra lời mời còn đang chờ. */
	public void accept() {
		leavePending(InvitationStatus.ACCEPTED);
	}

	/** Chuyển sang {@link InvitationStatus#DECLINED}. Người gọi phải đã kiểm tra lời mời còn đang chờ. */
	public void decline() {
		leavePending(InvitationStatus.DECLINED);
	}

	private void leavePending(InvitationStatus newStatus) {
		if (!isPending()) {
			throw new IllegalStateException("Lời mời id=" + this.id + " không còn ở trạng thái PENDING");
		}
		this.status = newStatus;
	}

	public Long getId() {
		return this.id;
	}

	public WorkGroup getGroup() {
		return this.group;
	}

	public User getInviter() {
		return this.inviter;
	}

	public String getInviteeEmail() {
		return this.inviteeEmail;
	}

	public GroupRole getRole() {
		return this.role;
	}

	public InvitationStatus getStatus() {
		return this.status;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

	public Instant getExpiresAt() {
		return this.expiresAt;
	}

}
