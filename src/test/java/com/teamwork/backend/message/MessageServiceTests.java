package com.teamwork.backend.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.message.dto.MessageResponse;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MessageServiceTests {

	private static final Instant T0 = Instant.parse("2026-12-01T08:00:00Z");

	@Autowired MessageService service;
	@Autowired JdbcTemplate jdbc;
	@Autowired WorkGroupRepository groups;
	@Autowired GroupMemberRepository memberships;
	@Autowired UserRepository users;
	@Autowired MessageRepository messages;

	private WorkGroup group;
	private WorkGroup otherGroup;
	private User member;
	private User outsider;

	@BeforeEach
	void setUp() {
		group = groups.save(new WorkGroup("Nhóm #16 service", null));
		otherGroup = groups.save(new WorkGroup("Nhóm khác #16", null));
		member = users.save(new User("Lê Thị Mai", "member16svc@example.com", "test"));
		outsider = users.save(new User("Người ngoài", "outsider16svc@example.com", "test"));
		memberships.save(new GroupMember(group, member, GroupRole.MEMBER));
		memberships.save(new GroupMember(otherGroup, outsider, GroupRole.LEADER));
	}

	@AfterEach
	void cleanDatabase() {
		messages.deleteAllInBatch();
		memberships.deleteAllInBatch();
		groups.deleteAllInBatch();
		users.deleteAllInBatch();
	}

	@Test
	void findRecentFiltersInclusiveRangeAndReturnsNewestLimitedInOldestFirstOrder() {
		long m1 = insert(group, member, "Tin 1", T0);
		long m2 = insert(group, member, "Tin 2", T0.plusSeconds(60));
		long m3 = insert(group, member, "Tin 3", T0.plusSeconds(120));
		long m4 = insert(group, member, "Tin 4", T0.plusSeconds(180));
		long m5 = insert(group, member, "Tin 5", T0.plusSeconds(240));
		insert(otherGroup, outsider, "Tin nhóm khác", T0.plusSeconds(150));

		// Không giới hạn hai đầu, lấy 3 tin gần nhất, trả về cũ -> mới
		List<MessageResponse> latestThree = service.findRecent(group.getId(), member.getId(), null, null, 3);
		assertThat(latestThree).extracting(MessageResponse::id).containsExactly(m3, m4, m5);
		assertThat(latestThree).extracting(MessageResponse::content).containsExactly("Tin 3", "Tin 4", "Tin 5");
		assertThat(latestThree.get(0).sender().fullName()).isEqualTo("Lê Thị Mai");

		// Khoảng [from, to] bao cả hai đầu
		List<MessageResponse> bounded = service.findRecent(
				group.getId(), member.getId(), T0.plusSeconds(60), T0.plusSeconds(180), 10);
		assertThat(bounded).extracting(MessageResponse::id).containsExactly(m2, m3, m4);

		// Chỉ có from (to = null)
		List<MessageResponse> fromOnly = service.findRecent(
				group.getId(), member.getId(), T0.plusSeconds(180), null, 10);
		assertThat(fromOnly).extracting(MessageResponse::id).containsExactly(m4, m5);

		// Chỉ có to (from = null)
		List<MessageResponse> toOnly = service.findRecent(
				group.getId(), member.getId(), null, T0.plusSeconds(120), 2);
		assertThat(toOnly).extracting(MessageResponse::id).containsExactly(m2, m3);

		// Cùng mốc thời gian: phân định theo id và vẫn trả cũ -> mới
		long tieA = insert(group, member, "Tie A", T0.plusSeconds(300));
		long tieB = insert(group, member, "Tie B", T0.plusSeconds(300));
		List<MessageResponse> tied = service.findRecent(
				group.getId(), member.getId(), T0.plusSeconds(300), T0.plusSeconds(300), 1);
		assertThat(tied).extracting(MessageResponse::id).containsExactly(tieB);
		List<MessageResponse> bothTied = service.findRecent(
				group.getId(), member.getId(), T0.plusSeconds(300), T0.plusSeconds(300), 2);
		assertThat(bothTied).extracting(MessageResponse::id).containsExactly(tieA, tieB);
		assertThat(m1).isLessThan(m2);
	}

	@Test
	void findRecentBlocksOutsidersWithNotFound() {
		assertThatThrownBy(() -> service.findRecent(group.getId(), outsider.getId(), null, null, 10))
			.isInstanceOf(BusinessException.class)
			.satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND));
	}

	private long insert(WorkGroup owner, User sender, String content, Instant createdAt) {
		return jdbc.queryForObject("""
				INSERT INTO messages (group_id, sender_id, content, created_at)
				VALUES (?, ?, ?, ?)
				RETURNING id
				""", Long.class, owner.getId(), sender.getId(), content, Timestamp.from(createdAt));
	}

}
