package com.teamwork.backend.common.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Kiểm tra quyền theo nhóm dùng chung (issue #12) với CSDL thật: nhóm A có một Trưởng nhóm và một thành viên
 * thường, nhóm B có Trưởng nhóm riêng, và một người không thuộc nhóm nào.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class GroupAccessServiceTests {

	@Autowired
	private GroupAccessService groupAccessService;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private User leaderA;

	private User memberA;

	private User leaderB;

	private User outsider;

	private long groupA;

	private long groupB;

	@BeforeEach
	void createGroups() {
		deleteAllData();
		this.leaderA = this.userRepository.save(new User("Nguyễn Văn A", "leader-a@example.com", "$2a$10$hash"));
		this.memberA = this.userRepository.save(new User("Trần Thị B", "member-a@example.com", "$2a$10$hash"));
		this.leaderB = this.userRepository.save(new User("Phạm Văn D", "leader-b@example.com", "$2a$10$hash"));
		this.outsider = this.userRepository.save(new User("Lê Văn C", "outsider@example.com", "$2a$10$hash"));

		WorkGroup a = this.workGroupRepository.save(new WorkGroup("Nhóm A", null));
		WorkGroup b = this.workGroupRepository.save(new WorkGroup("Nhóm B", null));
		this.groupMemberRepository.save(new GroupMember(a, this.leaderA, GroupRole.LEADER));
		this.groupMemberRepository.save(new GroupMember(a, this.memberA, GroupRole.MEMBER));
		this.groupMemberRepository.save(new GroupMember(b, this.leaderB, GroupRole.LEADER));
		this.groupA = a.getId();
		this.groupB = b.getId();
	}

	/** Các lớp test khác dùng chung CSDL và xóa bảng {@code users}; dòng thành viên còn lại sẽ chặn việc đó. */
	@AfterEach
	void deleteAllData() {
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	// ---------------------------------------------------------------- requireMember

	@Test
	void requireMemberReturnsCurrentRoleOfLeaderAndMember() {
		GroupMembership leader = this.groupAccessService.requireMember(this.groupA, this.leaderA.getId());
		assertThat(leader).isEqualTo(new GroupMembership(this.groupA, this.leaderA.getId(), GroupRole.LEADER));
		assertThat(leader.isLeader()).isTrue();

		GroupMembership member = this.groupAccessService.requireMember(this.groupA, this.memberA.getId());
		assertThat(member).isEqualTo(new GroupMembership(this.groupA, this.memberA.getId(), GroupRole.MEMBER));
		assertThat(member.isLeader()).isFalse();
	}

	/** Mục 6 của {@code docs/api/conventions.md}: người ngoài nhóm nhận đúng lỗi như khi nhóm không tồn tại. */
	@Test
	void outsiderAndMissingGroupGetSameNotFound() {
		long missingGroup = this.groupB + 1000;

		assertNotFound(() -> this.groupAccessService.requireMember(this.groupA, this.outsider.getId()));
		assertNotFound(() -> this.groupAccessService.requireMember(missingGroup, this.leaderA.getId()));
	}

	/** Truy cập chéo nhóm: là Trưởng nhóm ở nhóm này không cho quyền gì ở nhóm khác. */
	@Test
	void memberOfOneGroupCannotAccessAnotherGroup() {
		assertNotFound(() -> this.groupAccessService.requireMember(this.groupB, this.leaderA.getId()));
		assertNotFound(() -> this.groupAccessService.requireMember(this.groupB, this.memberA.getId()));
		assertNotFound(() -> this.groupAccessService.requireRole(this.groupB, this.leaderA.getId(), GroupRole.LEADER));
		assertNotFound(() -> this.groupAccessService.requireMember(this.groupA, this.leaderB.getId()));
	}

	// ---------------------------------------------------------------- requireRole

	@Test
	void leaderOnlyActionAllowsLeaderAndRejectsMemberWith403() {
		assertThat(this.groupAccessService.requireRole(this.groupA, this.leaderA.getId(), GroupRole.LEADER).role())
			.isEqualTo(GroupRole.LEADER);

		Long memberId = this.memberA.getId();
		assertThatThrownBy(() -> this.groupAccessService.requireRole(this.groupA, memberId, GroupRole.LEADER))
			.isInstanceOfSatisfying(BusinessException.class, (ex) -> {
				assertThat(ex.getErrorCode()).isEqualTo(CommonErrorCode.FORBIDDEN);
				assertThat(ex.getMessage()).isEqualTo("Chỉ Trưởng nhóm được thực hiện thao tác này");
			});
	}

	/** Kiểm tra thành viên đứng trước kiểm tra vai trò: người ngoài nhóm nhận 404, không nhận 403. */
	@Test
	void leaderOnlyActionReturns404NotForbiddenForOutsider() {
		assertNotFound(() -> this.groupAccessService.requireRole(this.groupA, this.outsider.getId(), GroupRole.LEADER));
		assertNotFound(() -> this.groupAccessService.requireRole(this.groupB + 1000, this.leaderA.getId(),
				GroupRole.LEADER));
	}

	@Test
	void memberLevelActionAllowsEveryMember() {
		assertThat(this.groupAccessService.requireRole(this.groupA, this.leaderA.getId(), GroupRole.MEMBER).role())
			.isEqualTo(GroupRole.LEADER);
		assertThat(this.groupAccessService.requireRole(this.groupA, this.memberA.getId(), GroupRole.MEMBER).role())
			.isEqualTo(GroupRole.MEMBER);
		assertNotFound(() -> this.groupAccessService.requireRole(this.groupA, this.outsider.getId(), GroupRole.MEMBER));
	}

	/** Quyền được đọc lại từ CSDL ở mỗi lần gọi, không lưu tạm: đổi vai trò hay bị loại khỏi nhóm có hiệu lực ngay. */
	@Test
	void roleIsReadFromDatabaseOnEveryCall() {
		Long memberId = this.memberA.getId();
		assertThatThrownBy(() -> this.groupAccessService.requireRole(this.groupA, memberId, GroupRole.LEADER))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));

		this.jdbcTemplate.update("UPDATE group_members SET role = 'LEADER' WHERE group_id = ? AND user_id = ?",
				this.groupA, memberId);
		assertThat(this.groupAccessService.requireRole(this.groupA, memberId, GroupRole.LEADER).role())
			.isEqualTo(GroupRole.LEADER);

		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?", this.groupA, memberId);
		assertNotFound(() -> this.groupAccessService.requireMember(this.groupA, memberId));
	}

	// ---------------------------------------------------------------- isMember

	@Test
	void isMemberReturnsTrueForMemberAndFalseForOutsiderOrMissingGroup() {
		assertThat(this.groupAccessService.isMember(this.groupA, this.leaderA.getId())).isTrue();
		assertThat(this.groupAccessService.isMember(this.groupA, this.memberA.getId())).isTrue();
		assertThat(this.groupAccessService.isMember(this.groupA, this.outsider.getId())).isFalse();
		assertThat(this.groupAccessService.isMember(this.groupB + 1000, this.leaderA.getId())).isFalse();
		assertThat(this.groupAccessService.isMember(null, this.leaderA.getId())).isFalse();
		assertThat(this.groupAccessService.isMember(this.groupA, null)).isFalse();
	}

	// ---------------------------------------------------------------- filterMemberIds

	@Test
	void filterMemberIdsKeepsOnlyCurrentMembersOfThatGroup() {
		Long missingUserId = this.outsider.getId() + 1000;
		List<Long> requested = Arrays.asList(this.leaderA.getId(), this.memberA.getId(), this.memberA.getId(),
				this.leaderB.getId(), this.outsider.getId(), missingUserId, null);

		assertThat(this.groupAccessService.filterMemberIds(this.groupA, requested))
			.containsExactlyInAnyOrder(this.leaderA.getId(), this.memberA.getId());
		assertThat(this.groupAccessService.filterMemberIds(this.groupB, requested))
			.containsExactly(this.leaderB.getId());
		assertThat(this.groupAccessService.filterMemberIds(this.groupB + 1000, requested)).isEmpty();
	}

	@Test
	void filterMemberIdsOfEmptyInputIsEmpty() {
		assertThat(this.groupAccessService.filterMemberIds(this.groupA, List.of())).isEmpty();
		assertThat(this.groupAccessService.filterMemberIds(this.groupA, Arrays.asList((Long) null))).isEmpty();
	}

	private static void assertNotFound(ThrowingCallable call) {
		assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class, (ex) -> {
			assertThat(ex.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND);
			assertThat(ex.getMessage()).isEqualTo("Không tìm thấy nhóm");
		});
	}

}
