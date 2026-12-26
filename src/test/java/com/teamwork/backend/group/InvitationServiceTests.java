package com.teamwork.backend.group;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.ErrorCode;
import com.teamwork.backend.group.dto.CreateInvitationRequest;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Hai request cùng lúc trên cùng một lời mời (issue #13, #35): kết quả phải giống như khi chạy lần lượt, nhờ khóa
 * dòng lời mời và chỉ mục duy nhất một phần của bảng {@code invitations}.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class InvitationServiceTests {

	@Autowired
	private InvitationService invitationService;

	@Autowired
	private InvitationRepository invitationRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private User leader;

	private User invitee;

	private WorkGroup group;

	@BeforeEach
	void createGroup() {
		deleteAllData();
		this.leader = this.userRepository.save(new User("Trần Hoàng Nam", "leader@example.com", "$2a$10$hash"));
		this.invitee = this.userRepository.save(new User("Nguyễn Minh Tuấn", "invitee@example.com", "$2a$10$hash"));
		this.group = this.workGroupRepository.save(new WorkGroup("Đồ án CNPM", null));
		this.groupMemberRepository.save(new GroupMember(this.group, this.leader, GroupRole.LEADER));
	}

	/** Các lớp test khác dùng chung CSDL và xóa bảng {@code users}; lời mời và thành viên còn lại sẽ chặn việc đó. */
	@AfterEach
	void deleteAllData() {
		this.invitationRepository.deleteAllInBatch();
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	/** Bấm "Tham gia nhóm" hai lần cùng lúc: đúng một lần thành công, chỉ có một dòng thành viên. */
	@RepeatedTest(3)
	void concurrentAcceptsCreateOnlyOneMembership() throws Exception {
		Invitation invitation = this.invitationRepository
			.save(new Invitation(this.group, this.leader, "invitee@example.com", Instant.now(), Duration.ofDays(7)));

		List<Outcome> outcomes = runTwiceConcurrently(
				() -> this.invitationService.accept(invitation.getId(), this.invitee.getId()));

		assertThat(outcomes).filteredOn(Outcome::succeeded).hasSize(1);
		assertThat(outcomes).filteredOn(outcome -> !outcome.succeeded())
			.singleElement()
			.extracting(Outcome::errorCode)
			.isEqualTo(GroupErrorCode.INVITATION_NOT_PENDING);
		Integer memberRows = this.jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM group_members WHERE group_id = ? AND user_id = ?", Integer.class,
				this.group.getId(), this.invitee.getId());
		assertThat(memberRows).isEqualTo(1);
		assertThat(this.invitationRepository.findById(invitation.getId()).orElseThrow().getStatus())
			.isEqualTo(InvitationStatus.ACCEPTED);
	}

	/** Trưởng nhóm bấm "Gửi lời mời" hai lần cùng lúc: chỉ có một lời mời đang chờ. */
	@RepeatedTest(3)
	void concurrentInvitesCreateOnlyOnePendingInvitation() throws Exception {
		List<Outcome> outcomes = runTwiceConcurrently(() -> this.invitationService.invite(this.group.getId(),
				this.leader.getId(), new CreateInvitationRequest("invitee@example.com")));

		assertThat(outcomes).filteredOn(Outcome::succeeded).hasSize(1);
		assertThat(outcomes).filteredOn(outcome -> !outcome.succeeded())
			.singleElement()
			.extracting(Outcome::errorCode)
			.isEqualTo(GroupErrorCode.INVITATION_ALREADY_PENDING);
		assertThat(this.invitationRepository.count()).isEqualTo(1);
	}

	/**
	 * Trưởng nhóm thu hồi đúng lúc người được mời bấm "Tham gia nhóm" (#35): đúng một thao tác thành công, và không có
	 * trường hợp lời mời đã thu hồi mà người đó vẫn vào nhóm.
	 */
	@RepeatedTest(3)
	void concurrentRevokeAndAcceptSucceedOnlyOnce() throws Exception {
		Invitation invitation = this.invitationRepository.save(
				new Invitation(this.group, this.leader, "invitee@example.com", Instant.now(), Duration.ofDays(7)));

		List<Outcome> outcomes = runConcurrently(() -> {
			this.invitationService.revoke(this.group.getId(), invitation.getId(), this.leader.getId());
			return null;
		}, () -> this.invitationService.accept(invitation.getId(), this.invitee.getId()));

		assertThat(outcomes).filteredOn(Outcome::succeeded).hasSize(1);
		assertThat(outcomes).filteredOn(outcome -> !outcome.succeeded())
			.singleElement()
			.extracting(Outcome::errorCode)
			.isEqualTo(GroupErrorCode.INVITATION_NOT_PENDING);
		boolean revokeWon = outcomes.get(0).succeeded();
		Integer memberRows = this.jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM group_members WHERE group_id = ? AND user_id = ?", Integer.class,
				this.group.getId(), this.invitee.getId());
		assertThat(memberRows).isEqualTo(revokeWon ? 0 : 1);
		assertThat(this.invitationRepository.findById(invitation.getId()).orElseThrow().getStatus())
			.isEqualTo(revokeWon ? InvitationStatus.REVOKED : InvitationStatus.ACCEPTED);
	}

	private static List<Outcome> runTwiceConcurrently(Callable<?> action) throws Exception {
		return runConcurrently(action, action);
	}

	/**
	 * Chạy mỗi {@code action} trên một luồng riêng, cùng xuất phát sau một tín hiệu chung. Lỗi nghiệp vụ được ghi lại
	 * làm kết quả, theo đúng thứ tự của {@code actions}; lỗi khác làm test thất bại.
	 */
	private static List<Outcome> runConcurrently(Callable<?>... actions) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(actions.length);
		try {
			List<Future<Outcome>> futures = new ArrayList<>();
			for (Callable<?> action : actions) {
				futures.add(executor.submit(() -> {
					assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
					try {
						action.call();
						return new Outcome(null);
					}
					catch (BusinessException ex) {
						return new Outcome(ex.getErrorCode());
					}
				}));
			}
			start.countDown();
			List<Outcome> outcomes = new ArrayList<>();
			for (Future<Outcome> future : futures) {
				try {
					outcomes.add(future.get(10, TimeUnit.SECONDS));
				}
				catch (ExecutionException ex) {
					throw new AssertionError("Lỗi không mong đợi khi chạy đồng thời", ex.getCause());
				}
			}
			return outcomes;
		}
		finally {
			executor.shutdownNow();
		}
	}

	/** Kết quả một lần chạy: {@code errorCode} là {@code null} khi thành công. */
	private record Outcome(ErrorCode errorCode) {

		boolean succeeded() {
			return this.errorCode == null;
		}

	}

}
