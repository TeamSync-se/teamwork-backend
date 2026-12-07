package com.teamwork.backend.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.group.dto.GroupResponse;
import com.teamwork.backend.group.dto.UpdateGroupRequest;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sửa nhóm và đổi vai trò khi có một giao dịch khác đang sửa cùng nhóm (#15), với CSDL thật. Mỗi test giữ giao dịch
 * thứ nhất ở trạng thái chưa commit, chạy yêu cầu thứ hai ở một luồng khác, kiểm tra yêu cầu đó phải chờ khóa dòng,
 * rồi mới cho giao dịch thứ nhất commit.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class GroupConcurrencyTests {

	/** Đủ lâu để yêu cầu thứ hai chạy tới câu lệnh bị khóa. */
	private static final long BLOCKED_CHECK_MILLIS = 500;

	@Autowired
	private GroupService groupService;

	@Autowired
	private GroupMemberService groupMemberService;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private PlatformTransactionManager transactionManager;

	private final ExecutorService executor = Executors.newFixedThreadPool(2);

	private User leaderA;

	private User memberB;

	private User memberC;

	private long groupId;

	@BeforeEach
	void createGroup() {
		deleteAllData();
		this.leaderA = this.userRepository.save(new User("Nguyễn Minh Tuấn", "tuan@example.com", "$2a$10$hash"));
		this.memberB = this.userRepository.save(new User("Trần Hoàng Nam", "nam@example.com", "$2a$10$hash"));
		this.memberC = this.userRepository.save(new User("Lê Thị Mai", "mai@example.com", "$2a$10$hash"));
		WorkGroup group = this.workGroupRepository.save(new WorkGroup("Đồ án CNPM", "Mô tả cũ"));
		this.groupMemberRepository.save(new GroupMember(group, this.leaderA, GroupRole.LEADER));
		this.groupMemberRepository.save(new GroupMember(group, this.memberB, GroupRole.MEMBER));
		this.groupMemberRepository.save(new GroupMember(group, this.memberC, GroupRole.MEMBER));
		this.groupId = group.getId();
	}

	/** Ngắt các luồng còn chạy (khi test lỗi giữa chừng) để giao dịch đang giữ khóa kết thúc trước khi xóa dữ liệu. */
	@AfterEach
	void stopThreadsAndDeleteData() throws InterruptedException {
		this.executor.shutdownNow();
		this.executor.awaitTermination(10, TimeUnit.SECONDS);
		deleteAllData();
	}

	private void deleteAllData() {
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	/**
	 * Hai lần sửa nhóm cùng lúc, mỗi lần chỉ gửi một trường. Lần thứ hai phải chờ lần thứ nhất commit rồi mới đọc
	 * nhóm, nên trường nó không gửi giữ giá trị lần thứ nhất vừa lưu, không bị ghi đè về giá trị cũ.
	 */
	@Test
	void concurrentUpdatesOfDifferentFieldsKeepBothChanges() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		Future<?> renaming = runInHeldTransaction(() -> this.groupService.updateGroup(this.leaderA.getId(),
				this.groupId, new UpdateGroupRequest(true, "Tên mới", false, null)), release);

		Future<GroupResponse> describing = this.executor.submit(() -> this.groupService.updateGroup(
				this.leaderA.getId(), this.groupId, new UpdateGroupRequest(false, null, true, "Mô tả mới")));
		assertThatThrownBy(() -> describing.get(BLOCKED_CHECK_MILLIS, TimeUnit.MILLISECONDS))
			.isInstanceOf(TimeoutException.class);

		release.countDown();
		renaming.get(10, TimeUnit.SECONDS);
		GroupResponse response = describing.get(10, TimeUnit.SECONDS);
		assertThat(response.name()).isEqualTo("Tên mới");
		assertThat(response.description()).isEqualTo("Mô tả mới");

		assertThat(this.jdbcTemplate.queryForMap("SELECT name, description FROM work_groups WHERE id = ?",
				this.groupId))
			.containsEntry("name", "Tên mới")
			.containsEntry("description", "Mô tả mới");
	}

	/**
	 * A chuyển quyền cho B và cho C gần như cùng lúc. Yêu cầu thứ hai đã qua bước kiểm tra Trưởng nhóm (lúc đó A vẫn
	 * là Trưởng nhóm), rồi chờ khóa dòng của A; khi được chạy tiếp thì thấy A đã là thành viên thường, nên nhận 403.
	 * Nhóm chỉ có một Trưởng nhóm là B.
	 */
	@Test
	void concurrentTransfersLeaveExactlyOneLeader() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		Future<?> first = runInHeldTransaction(
				() -> this.groupMemberService.changeRole(this.groupId, this.memberB.getId(), GroupRole.LEADER,
						this.leaderA.getId()),
				release);

		Future<Throwable> second = this.executor.submit(() -> catchThrowable(() -> this.groupMemberService
			.changeRole(this.groupId, this.memberC.getId(), GroupRole.LEADER, this.leaderA.getId())));
		assertThatThrownBy(() -> second.get(BLOCKED_CHECK_MILLIS, TimeUnit.MILLISECONDS))
			.isInstanceOf(TimeoutException.class);

		release.countDown();
		first.get(10, TimeUnit.SECONDS);
		assertThat(second.get(10, TimeUnit.SECONDS)).isInstanceOfSatisfying(BusinessException.class,
				exception -> assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));

		assertThat(rolesInGroup()).containsExactlyInAnyOrderEntriesOf(Map.of(this.leaderA.getId(), "MEMBER",
				this.memberB.getId(), "LEADER", this.memberC.getId(), "MEMBER"));
	}

	/**
	 * A chuyển quyền cho B đúng lúc B đang bị loại khỏi nhóm. Bước hạ quyền A đã chạy, nhưng bước nâng B không còn
	 * dòng nào để sửa: yêu cầu nhận 404 và cả giao dịch được hoàn tác, A vẫn là Trưởng nhóm.
	 */
	@Test
	void transferToMemberBeingRemovedIsRolledBack() throws Exception {
		CountDownLatch release = new CountDownLatch(1);
		Future<?> removal = runInHeldTransaction(
				() -> this.groupMemberService.removeMember(this.groupId, this.memberB.getId(), this.leaderA.getId()),
				release);

		Future<Throwable> transfer = this.executor.submit(() -> catchThrowable(() -> this.groupMemberService
			.changeRole(this.groupId, this.memberB.getId(), GroupRole.LEADER, this.leaderA.getId())));
		assertThatThrownBy(() -> transfer.get(BLOCKED_CHECK_MILLIS, TimeUnit.MILLISECONDS))
			.isInstanceOf(TimeoutException.class);

		release.countDown();
		removal.get(10, TimeUnit.SECONDS);
		assertThat(transfer.get(10, TimeUnit.SECONDS)).isInstanceOfSatisfying(BusinessException.class, exception -> {
			assertThat(exception.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND);
			assertThat(exception.getMessage()).isEqualTo("Không tìm thấy thành viên");
		});

		assertThat(rolesInGroup()).containsExactlyInAnyOrderEntriesOf(
				Map.of(this.leaderA.getId(), "LEADER", this.memberC.getId(), "MEMBER"));
	}

	/**
	 * Chạy {@code action} trong một giao dịch ở luồng riêng và giữ giao dịch chưa commit tới khi {@code release} được
	 * mở. Chỉ trả về khi {@code action} đã chạy xong, tức các dòng nó sửa đang bị khóa.
	 */
	private Future<?> runInHeldTransaction(Runnable action, CountDownLatch release) throws InterruptedException {
		CountDownLatch actionDone = new CountDownLatch(1);
		TransactionTemplate transaction = new TransactionTemplate(this.transactionManager);
		Future<?> future = this.executor.submit(() -> transaction.executeWithoutResult((status) -> {
			action.run();
			actionDone.countDown();
			try {
				release.await(10, TimeUnit.SECONDS);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		}));
		assertThat(actionDone.await(10, TimeUnit.SECONDS)).as("giao dịch thứ nhất chạy xong thao tác").isTrue();
		return future;
	}

	private Map<Long, String> rolesInGroup() {
		return this.jdbcTemplate
			.queryForList("SELECT user_id, role FROM group_members WHERE group_id = ?", this.groupId)
			.stream()
			.collect(Collectors.toMap((row) -> ((Number) row.get("user_id")).longValue(),
					(row) -> (String) row.get("role")));
	}

}
