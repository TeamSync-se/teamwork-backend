package com.teamwork.backend.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.group.dto.CreateGroupRequest;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Tạo nhóm với CSDL thật, riêng bước gán Trưởng nhóm được thay bằng mock để giả lập lỗi.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class GroupServiceTests {

	@Autowired
	private GroupService groupService;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private UserRepository userRepository;

	@MockitoBean
	private GroupMemberRepository groupMemberRepository;

	@AfterEach
	void deleteAllData() {
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	/** UC03 bước 5: nhóm và quyền Trưởng nhóm được lưu trong cùng một giao dịch, lỗi một bước thì không lưu gì. */
	@Test
	void groupIsNotSavedWhenAssigningLeaderFails() {
		User creator = this.userRepository.save(new User("Nguyễn Văn A", "leader@example.com", "$2a$10$hash"));
		given(this.groupMemberRepository.save(any(GroupMember.class)))
			.willThrow(new IllegalStateException("Lỗi giả khi lưu thành viên"));

		assertThatThrownBy(() -> this.groupService.createGroup(creator.getId(), new CreateGroupRequest("Nhóm A", null)))
			.isInstanceOf(IllegalStateException.class);

		assertThat(this.workGroupRepository.count()).isZero();
	}

}
