package com.teamwork.backend.thread;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.task.Task;
import com.teamwork.backend.task.TaskRepository;
import com.teamwork.backend.thread.dto.ThreadMessageResponse;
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
class ThreadMessageServiceTests {

	private static final Instant T0 = Instant.parse("2026-12-01T08:00:00Z");

	@Autowired ThreadMessageService service;
	@Autowired JdbcTemplate jdbc;
	@Autowired WorkGroupRepository groups;
	@Autowired GroupMemberRepository memberships;
	@Autowired UserRepository users;
	@Autowired TaskRepository tasks;
	@Autowired ThreadMessageRepository threadMessages;

	private WorkGroup group;
	private WorkGroup otherGroup;
	private User member;
	private User outsider;
	private Long resourceId;
	private Long otherResourceId;
	private Long taskId;
	private Long otherGroupResourceId;
	private Long otherGroupTaskId;

	@BeforeEach
	void setUp() {
		group = groups.save(new WorkGroup("Nhóm #24 service", null));
		otherGroup = groups.save(new WorkGroup("Nhóm khác #24", null));
		member = users.save(new User("Lê Thị Mai", "member24svc@example.com", "test"));
		outsider = users.save(new User("Người ngoài", "outsider24svc@example.com", "test"));
		memberships.save(new GroupMember(group, member, GroupRole.MEMBER));
		memberships.save(new GroupMember(otherGroup, outsider, GroupRole.LEADER));

		resourceId = insertResource(group.getId(), member.getId(), "tai-lieu-1.pdf");
		otherResourceId = insertResource(group.getId(), member.getId(), "tai-lieu-2.pdf");
		taskId = tasks.save(new Task(group.getId(), "Nhiệm vụ 1", null, LocalDate.of(2026, 12, 20), member.getId(),
				member.getId(), T0))
			.getId();
		otherGroupResourceId = insertResource(otherGroup.getId(), outsider.getId(), "tai-lieu-nhom-khac.pdf");
		otherGroupTaskId = tasks.save(new Task(otherGroup.getId(), "Nhiệm vụ nhóm khác", null,
				LocalDate.of(2026, 12, 20), outsider.getId(), outsider.getId(), T0))
			.getId();
	}

	@AfterEach
	void cleanDatabase() {
		threadMessages.deleteAllInBatch();
		jdbc.update("DELETE FROM resources");
		tasks.deleteAllInBatch();
		memberships.deleteAllInBatch();
		groups.deleteAllInBatch();
		users.deleteAllInBatch();
	}

	@Test
	void findRecentFiltersInclusiveRangeTargetAndReturnsNewestLimitedInOldestFirstOrder() {
		// Thread rỗng trả về danh sách rỗng hợp lệ
		assertThat(service.findRecent(group.getId(), member.getId(), ThreadTargetType.RESOURCE, resourceId, null, null,
				10))
			.isEmpty();

		long m1 = insert(group.getId(), ThreadTargetType.RESOURCE, resourceId, member, "R1", T0);
		long m2 = insert(group.getId(), ThreadTargetType.RESOURCE, resourceId, member, "R2", T0.plusSeconds(60));
		long m3 = insert(group.getId(), ThreadTargetType.RESOURCE, resourceId, member, "R3", T0.plusSeconds(120));
		long m4 = insert(group.getId(), ThreadTargetType.RESOURCE, resourceId, member, "R4", T0.plusSeconds(120));
		long m5 = insert(group.getId(), ThreadTargetType.RESOURCE, resourceId, member, "R5", T0.plusSeconds(180));

		// Các thread khác không được lẫn vào kết quả
		insert(group.getId(), ThreadTargetType.RESOURCE, otherResourceId, member, "R khác id", T0.plusSeconds(90));
		long t1 = insert(group.getId(), ThreadTargetType.TASK, taskId, member, "T1", T0.plusSeconds(90));
		insert(otherGroup.getId(), ThreadTargetType.TASK, otherGroupTaskId, outsider, "Nhóm khác", T0.plusSeconds(90));

		// Không giới hạn hai đầu, lấy 3 phản hồi gần nhất, trả về cũ -> mới (kể cả tie createdAt)
		List<ThreadMessageResponse> latestThree = service.findRecent(group.getId(), member.getId(),
				ThreadTargetType.RESOURCE, resourceId, null, null, 3);
		assertThat(latestThree).extracting(ThreadMessageResponse::id).containsExactly(m3, m4, m5);
		assertThat(latestThree).extracting(ThreadMessageResponse::content).containsExactly("R3", "R4", "R5");
		assertThat(latestThree.get(0).sender().fullName()).isEqualTo("Lê Thị Mai");

		// Khoảng [from, to] bao cả hai đầu
		List<ThreadMessageResponse> between = service.findRecent(group.getId(), member.getId(),
				ThreadTargetType.RESOURCE, resourceId, T0.plusSeconds(60), T0.plusSeconds(120), 10);
		assertThat(between).extracting(ThreadMessageResponse::id).containsExactly(m2, m3, m4);

		// Chỉ có from
		List<ThreadMessageResponse> fromOnly = service.findRecent(group.getId(), member.getId(),
				ThreadTargetType.RESOURCE, resourceId, T0.plusSeconds(120), null, 10);
		assertThat(fromOnly).extracting(ThreadMessageResponse::id).containsExactly(m3, m4, m5);

		// Chỉ có to
		List<ThreadMessageResponse> toOnly = service.findRecent(group.getId(), member.getId(),
				ThreadTargetType.RESOURCE, resourceId, null, T0.plusSeconds(60), 10);
		assertThat(toOnly).extracting(ThreadMessageResponse::id).containsExactly(m1, m2);

		// Thread của TASK tách biệt hoàn toàn
		List<ThreadMessageResponse> taskThread = service.findRecent(group.getId(), member.getId(),
				ThreadTargetType.TASK, taskId, null, null, 10);
		assertThat(taskThread).extracting(ThreadMessageResponse::id).containsExactly(t1);

		// from > to trả về danh sách rỗng
		assertThat(service.findRecent(group.getId(), member.getId(), ThreadTargetType.RESOURCE, resourceId,
				T0.plusSeconds(180), T0.plusSeconds(60), 10))
			.isEmpty();
	}

	@Test
	void findRecentRequiresMembershipAndTargetInGroup() {
		assertThatThrownBy(() -> service.findRecent(group.getId(), outsider.getId(), ThreadTargetType.RESOURCE,
				resourceId, null, null, 10))
			.isInstanceOf(BusinessException.class)
			.extracting(ex -> ((BusinessException) ex).getErrorCode())
			.isEqualTo(CommonErrorCode.NOT_FOUND);

		assertThatThrownBy(() -> service.findRecent(group.getId(), member.getId(), ThreadTargetType.RESOURCE,
				otherGroupResourceId, null, null, 10))
			.isInstanceOf(BusinessException.class)
			.extracting(ex -> ((BusinessException) ex).getErrorCode())
			.isEqualTo(CommonErrorCode.NOT_FOUND);

		assertThatThrownBy(() -> service.findRecent(group.getId(), member.getId(), ThreadTargetType.TASK,
				otherGroupTaskId, null, null, 10))
			.isInstanceOf(BusinessException.class)
			.extracting(ex -> ((BusinessException) ex).getErrorCode())
			.isEqualTo(CommonErrorCode.NOT_FOUND);

		assertThatThrownBy(() -> service.findRecent(group.getId(), member.getId(), ThreadTargetType.RESOURCE,
				999999999L, null, null, 10))
			.isInstanceOf(BusinessException.class)
			.extracting(ex -> ((BusinessException) ex).getErrorCode())
			.isEqualTo(CommonErrorCode.NOT_FOUND);

		assertThatThrownBy(() -> service.findRecent(group.getId(), member.getId(), ThreadTargetType.TASK,
				999999999L, null, null, 10))
			.isInstanceOf(BusinessException.class)
			.extracting(ex -> ((BusinessException) ex).getErrorCode())
			.isEqualTo(CommonErrorCode.NOT_FOUND);
	}

	private long insertResource(Long groupId, Long uploaderId, String fileName) {
		return jdbc.queryForObject("""
				INSERT INTO resources (group_id, uploader_id, file_name, content_type, size_bytes, storage_key)
				VALUES (?, ?, ?, 'application/pdf', 128, ?)
				RETURNING id
				""", Long.class, groupId, uploaderId, fileName, "test/" + UUID.randomUUID());
	}

	private long insert(Long groupId, ThreadTargetType targetType, Long targetId, User sender, String content,
			Instant createdAt) {
		return jdbc.queryForObject("""
				INSERT INTO thread_messages (group_id, target_type, target_id, sender_id, content, created_at)
				VALUES (?, ?, ?, ?, ?, ?)
				RETURNING id
				""", Long.class, groupId, targetType.name(), targetId, sender.getId(), content,
				Timestamp.from(createdAt));
	}

}
