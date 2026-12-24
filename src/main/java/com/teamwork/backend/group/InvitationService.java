package com.teamwork.backend.group;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.error.FieldErrorDetail;
import com.teamwork.backend.common.error.FieldValidationException;
import com.teamwork.backend.config.InvitationProperties;
import com.teamwork.backend.group.dto.CreateInvitationRequest;
import com.teamwork.backend.group.dto.GroupInvitationResponse;
import com.teamwork.backend.group.dto.GroupResponse;
import com.teamwork.backend.group.dto.ReceivedInvitationResponse;
import com.teamwork.backend.group.dto.SentInvitationResponse;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Mời thành viên, xem, chấp nhận và từ chối lời mời (issue #13, FR-05, UC04, UC05); hạn và thu hồi lời mời (issue
 * #35, UC05 kịch bản 2a). Mọi {@code userId} ở đây là id lấy từ token, không lấy từ dữ liệu frontend gửi lên.
 * <p>
 * Lời mời thuộc về người được mời qua email (PA03 mục 4.2.4): người gọi chỉ thấy và phản hồi được lời mời gửi tới
 * email tài khoản của chính mình. Lời mời cũng là của nhóm chứ không của riêng người gửi: người gửi bị hạ vai trò hay
 * bị loại khỏi nhóm thì lời mời vẫn còn hiệu lực, và Trưởng nhóm hiện tại thu hồi được mọi lời mời đang chờ của nhóm.
 * <p>
 * Lời mời đang chờ đã tới hạn được đổi sang {@code EXPIRED} khi đọc tới (PA03 mục 4.2.4), không có bộ định thời
 * riêng.
 */
@Service
public class InvitationService {

	private static final String INVITATION_NOT_FOUND_MESSAGE = "Không tìm thấy lời mời";

	private static final String EMAIL_NOT_REGISTERED_MESSAGE = "Email này chưa đăng ký tài khoản";

	private static final String CALLER_ALREADY_MEMBER_MESSAGE = "Bạn đã là thành viên của nhóm này";

	private final InvitationRepository invitationRepository;

	private final GroupMemberRepository groupMemberRepository;

	private final WorkGroupRepository workGroupRepository;

	private final UserRepository userRepository;

	private final GroupAccessService groupAccessService;

	private final Clock clock;

	private final InvitationProperties invitationProperties;

	private final ApplicationEventPublisher events;

	public InvitationService(InvitationRepository invitationRepository, GroupMemberRepository groupMemberRepository,
			WorkGroupRepository workGroupRepository, UserRepository userRepository,
			GroupAccessService groupAccessService, Clock clock, InvitationProperties invitationProperties,
			ApplicationEventPublisher events) {
		this.invitationRepository = invitationRepository;
		this.groupMemberRepository = groupMemberRepository;
		this.workGroupRepository = workGroupRepository;
		this.userRepository = userRepository;
		this.groupAccessService = groupAccessService;
		this.clock = clock;
		this.invitationProperties = invitationProperties;
		this.events = events;
	}

	/**
	 * Trưởng nhóm mời một người đã có tài khoản vào nhóm (UC04 bước 3 đến 5). Lời mời luôn cho vai trò
	 * {@code MEMBER} và hết hạn sau {@code INVITATION_TTL} kể từ lúc gửi. Lời mời cũ đang chờ mà đã quá hạn của
	 * cùng email được đổi sang {@code EXPIRED} trước, nên không chặn việc mời lại. Email mời được gửi sau khi giao
	 * dịch commit ({@link InvitationEmailListener}).
	 *
	 * @throws BusinessException với mã {@code NOT_FOUND} khi nhóm không tồn tại hoặc người gọi không thuộc nhóm; với
	 * mã {@code FORBIDDEN} khi người gọi không phải Trưởng nhóm; với mã {@link GroupErrorCode#ALREADY_MEMBER} hoặc
	 * {@link GroupErrorCode#INVITATION_ALREADY_PENDING}
	 * @throws FieldValidationException khi email chưa đăng ký tài khoản
	 */
	@Transactional
	public SentInvitationResponse invite(Long groupId, Long userId, CreateInvitationRequest request) {
		// Kiểm tra quyền trước khi tra email, để chỉ Trưởng nhóm biết được một email đã đăng ký hay chưa.
		this.groupAccessService.requireRole(groupId, userId, GroupRole.LEADER);

		String inviteeEmail = User.normalizeEmail(request.email());
		User invitee = this.userRepository.findByEmail(inviteeEmail)
			.orElseThrow(() -> new FieldValidationException(
					List.of(new FieldErrorDetail("email", EMAIL_NOT_REGISTERED_MESSAGE))));
		if (this.groupMemberRepository.findRole(groupId, invitee.getId()).isPresent()) {
			throw new BusinessException(GroupErrorCode.ALREADY_MEMBER);
		}
		Instant now = Instant.now(this.clock);
		this.invitationRepository.expirePendingOfInviteeInGroup(groupId, inviteeEmail, now);
		if (this.invitationRepository.existsByGroupIdAndInviteeEmailAndStatus(groupId, inviteeEmail,
				InvitationStatus.PENDING)) {
			throw new BusinessException(GroupErrorCode.INVITATION_ALREADY_PENDING);
		}

		Invitation invitation = new Invitation(this.workGroupRepository.getReferenceById(groupId),
				this.userRepository.getReferenceById(userId), inviteeEmail, now, this.invitationProperties.ttl());
		try {
			invitation = this.invitationRepository.saveAndFlush(invitation);
		}
		catch (DataIntegrityViolationException ex) {
			// Hai lời mời cùng email gửi gần như cùng lúc đều qua được bước kiểm tra ở trên; chỉ mục duy nhất một
			// phần chặn lời mời đến sau. Lỗi CSDL khác vẫn ném ra để thành lỗi 500.
			if (!violatesPendingUniqueIndex(ex)) {
				throw ex;
			}
			throw new BusinessException(GroupErrorCode.INVITATION_ALREADY_PENDING,
					GroupErrorCode.INVITATION_ALREADY_PENDING.defaultMessage(), ex);
		}
		this.events.publishEvent(new InvitationCreatedEvent(invitation.getId(), invitee.getId()));
		return SentInvitationResponse.from(invitation);
	}

	/**
	 * Các lời mời đang chờ, chưa hết hạn, gửi tới email của người gọi, mới nhất đứng đầu (UC05 bước 1 đến 3). Lời
	 * mời đã quá hạn được đổi sang {@code EXPIRED} nên không có trong danh sách; vì vậy hàm này có ghi CSDL.
	 *
	 * @throws BusinessException với mã {@code UNAUTHORIZED} khi token còn hạn nhưng tài khoản không còn tồn tại
	 */
	@Transactional
	public List<ReceivedInvitationResponse> getMyInvitations(Long userId) {
		User caller = findCaller(userId);
		this.invitationRepository.expirePendingOfInvitee(caller.getEmail(), Instant.now(this.clock));
		return this.invitationRepository.findPendingByInviteeEmail(caller.getEmail())
			.stream()
			.map(ReceivedInvitationResponse::from)
			.toList();
	}

	/**
	 * Chấp nhận lời mời: thêm người gọi vào nhóm với vai trò ghi trong lời mời và chuyển lời mời sang
	 * {@code ACCEPTED} trong cùng một giao dịch (UC05 bước 4, 5).
	 *
	 * @return nhóm vừa vào, nhìn từ phía người gọi
	 * @throws BusinessException với mã {@code NOT_FOUND} khi lời mời không tồn tại hoặc không gửi tới email của
	 * người gọi; với mã {@link GroupErrorCode#INVITATION_NOT_PENDING} khi lời mời đã được xử lý hoặc đã bị thu hồi;
	 * với mã {@link GroupErrorCode#ALREADY_MEMBER} khi người gọi đã thuộc nhóm
	 * @throws InvitationExpiredException khi lời mời đã quá hạn; lời mời được đổi sang {@code EXPIRED}
	 */
	@Transactional(noRollbackFor = InvitationExpiredException.class)
	public GroupResponse accept(Long invitationId, Long userId) {
		User caller = findCaller(userId);
		Invitation invitation = findPendingInvitationForUpdate(invitationId, caller);
		WorkGroup group = invitation.getGroup();
		if (this.groupMemberRepository.findRole(group.getId(), userId).isPresent()) {
			// Luồng bình thường không xảy ra, vì không mời được người đã là thành viên. Báo lỗi rõ ràng thay vì để
			// ràng buộc UNIQUE của group_members gây lỗi 500.
			throw new BusinessException(GroupErrorCode.ALREADY_MEMBER, CALLER_ALREADY_MEMBER_MESSAGE);
		}
		invitation.accept();
		this.groupMemberRepository.save(new GroupMember(group, caller, invitation.getRole()));
		return this.groupMemberRepository.findGroupOfUser(userId, group.getId())
			.orElseThrow(() -> new IllegalStateException("Không đọc được nhóm id=" + group.getId()
					+ " ngay sau khi thêm người dùng id=" + userId));
	}

	/**
	 * Từ chối lời mời; người gọi không vào nhóm (UC05 kịch bản 4a).
	 *
	 * @throws BusinessException như {@link #accept}, trừ {@code ALREADY_MEMBER}
	 * @throws InvitationExpiredException như {@link #accept}
	 */
	@Transactional(noRollbackFor = InvitationExpiredException.class)
	public void decline(Long invitationId, Long userId) {
		User caller = findCaller(userId);
		findPendingInvitationForUpdate(invitationId, caller).decline();
	}

	/**
	 * Các lời mời đang chờ, chưa hết hạn, của nhóm, mới nhất đứng đầu (#35). Chỉ Trưởng nhóm xem được. Lời mời đã
	 * quá hạn được đổi sang {@code EXPIRED} nên không có trong danh sách.
	 *
	 * @throws BusinessException với mã {@code NOT_FOUND} khi nhóm không tồn tại hoặc người gọi không thuộc nhóm; với
	 * mã {@code FORBIDDEN} khi người gọi không phải Trưởng nhóm
	 */
	@Transactional
	public List<GroupInvitationResponse> getGroupInvitations(Long groupId, Long userId) {
		this.groupAccessService.requireRole(groupId, userId, GroupRole.LEADER);
		this.invitationRepository.expirePendingOfGroup(groupId, Instant.now(this.clock));
		return this.invitationRepository.findPendingByGroupId(groupId)
			.stream()
			.map(GroupInvitationResponse::from)
			.toList();
	}

	/**
	 * Trưởng nhóm thu hồi một lời mời đang chờ của nhóm, kể cả lời mời do người khác gửi (#35, UC05 kịch bản 2a).
	 * Dòng lời mời bị khóa, nên thu hồi và chấp nhận cùng lúc chỉ một thao tác thành công.
	 *
	 * @throws BusinessException như {@link #getGroupInvitations}; với mã {@code NOT_FOUND} khi lời mời không tồn tại
	 * hoặc thuộc nhóm khác; với mã {@link GroupErrorCode#INVITATION_NOT_PENDING} khi lời mời đã được xử lý hoặc đã
	 * bị thu hồi
	 * @throws InvitationExpiredException khi lời mời đã quá hạn; lời mời được đổi sang {@code EXPIRED}
	 */
	@Transactional(noRollbackFor = InvitationExpiredException.class)
	public void revoke(Long groupId, Long invitationId, Long userId) {
		this.groupAccessService.requireRole(groupId, userId, GroupRole.LEADER);
		Invitation invitation = this.invitationRepository.findByIdAndGroupIdForUpdate(invitationId, groupId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, INVITATION_NOT_FOUND_MESSAGE));
		requireStillPending(invitation);
		invitation.revoke();
	}

	/**
	 * Lời mời {@code invitationId} gửi tới email của {@code caller}, đã khóa dòng. Lời mời của người khác trả cùng lỗi
	 * như lời mời không tồn tại, để không dò được lời mời nào có tồn tại.
	 */
	private Invitation findPendingInvitationForUpdate(Long invitationId, User caller) {
		Invitation invitation = this.invitationRepository
			.findByIdAndInviteeEmailForUpdate(invitationId, caller.getEmail())
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, INVITATION_NOT_FOUND_MESSAGE));
		requireStillPending(invitation);
		return invitation;
	}

	/**
	 * Bảo đảm lời mời đã khóa còn đang chờ và chưa hết hạn. Lời mời hết hạn luôn trả {@code INVITATION_EXPIRED}, dù
	 * đã được đổi sang {@code EXPIRED} từ trước (ví dụ khi một API danh sách đọc tới) hay chưa;
	 * {@code INVITATION_NOT_PENDING} chỉ dành cho lời mời đã chấp nhận, từ chối hoặc thu hồi. Lời mời quá hạn mà còn
	 * {@code PENDING} được đổi sang {@code EXPIRED} trước khi ném lỗi; hàm gọi phải khai báo
	 * {@code noRollbackFor = InvitationExpiredException.class} để thay đổi này được lưu.
	 */
	private void requireStillPending(Invitation invitation) {
		if (invitation.getStatus() == InvitationStatus.EXPIRED) {
			throw new InvitationExpiredException();
		}
		if (!invitation.isPending()) {
			throw new BusinessException(GroupErrorCode.INVITATION_NOT_PENDING);
		}
		if (invitation.isExpiredAt(Instant.now(this.clock))) {
			invitation.expire();
			throw new InvitationExpiredException();
		}
	}

	/** Token còn hạn nhưng tài khoản không còn: trả 401 như {@code GET /api/users/me}. */
	private User findCaller(Long userId) {
		return this.userRepository.findById(userId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
	}

	/**
	 * Spring chỉ trả {@link DataIntegrityViolationException} chung; tên chỉ mục bị vi phạm nằm trong lỗi gốc của
	 * Hibernate.
	 */
	private static boolean violatesPendingUniqueIndex(DataIntegrityViolationException ex) {
		return ex.getCause() instanceof ConstraintViolationException violation
				&& Invitation.PENDING_UNIQUE_INDEX.equals(violation.getConstraintName());
	}

}
