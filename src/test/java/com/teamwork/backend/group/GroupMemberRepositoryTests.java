package com.teamwork.backend.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class GroupMemberRepositoryTests {

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private UserRepository userRepository;

	/** Các lớp test khác dùng chung CSDL và xóa bảng {@code users}; dòng thành viên còn lại sẽ chặn việc đó. */
	@AfterEach
	void deleteAllData() {
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	/** Một người không xuất hiện hai lần trong cùng một nhóm, kể cả với vai trò khác. */
	@Test
	void addingSameUserToSameGroupTwiceViolatesUniqueConstraint() {
		User user = this.userRepository.save(new User("Nguyễn Văn A", "member@example.com", "$2a$10$hash"));
		WorkGroup group = this.workGroupRepository.save(new WorkGroup("Nhóm A", null));
		this.groupMemberRepository.saveAndFlush(new GroupMember(group, user, GroupRole.LEADER));

		assertThatThrownBy(
				() -> this.groupMemberRepository.saveAndFlush(new GroupMember(group, user, GroupRole.MEMBER)))
			.isInstanceOf(DataIntegrityViolationException.class)
			.cause()
			.isInstanceOfSatisfying(ConstraintViolationException.class,
					(violation) -> assertThat(violation.getConstraintName()).isEqualTo("group_members_group_user_key"));
	}

	/** Cùng một người thuộc được nhiều nhóm. */
	@Test
	void sameUserCanJoinManyGroups() {
		User user = this.userRepository.save(new User("Nguyễn Văn A", "member@example.com", "$2a$10$hash"));
		WorkGroup first = this.workGroupRepository.save(new WorkGroup("Nhóm A", null));
		WorkGroup second = this.workGroupRepository.save(new WorkGroup("Nhóm B", null));

		this.groupMemberRepository.saveAndFlush(new GroupMember(first, user, GroupRole.LEADER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(second, user, GroupRole.MEMBER));

		assertThat(this.groupMemberRepository.findGroupsOfUser(user.getId())).hasSize(2);
	}

}
