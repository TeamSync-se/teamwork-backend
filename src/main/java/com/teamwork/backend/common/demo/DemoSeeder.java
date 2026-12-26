package com.teamwork.backend.common.demo;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.InvitationStatus;
import com.teamwork.backend.meeting.MeetingStatus;
import com.teamwork.backend.task.TaskStatus;
import com.teamwork.backend.user.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tạo bộ dữ liệu mẫu cho demo và cho frontend thử (#33). Danh sách tài khoản và tình huống: {@code docs/du-lieu-mau.md}.
 * <p>
 * Ghi thẳng bằng SQL thay vì qua service và entity của từng phân hệ, vì dữ liệu mẫu cần thời điểm tạo và hạn trong quá
 * khứ mà API cố ý không cho nhập, và vì service phát sự kiện (thông báo, email, WebSocket).
 * <p>
 * Toàn bộ dữ liệu và dòng đánh dấu trong {@code demo_seed_history} nằm trong một giao dịch. Đã có dòng đánh dấu thì bỏ
 * qua, nên chạy lại không ghi đè hay phục hồi dữ liệu người dùng đã đổi. Lỗi thì ném ra để backend dừng khởi động.
 */
public class DemoSeeder implements ApplicationRunner {

	static final String SEED_KEY = "demo-v1";

	static final String AN = "an@demo.example.com";

	static final String BINH = "binh@demo.example.com";

	static final String CHI = "chi@demo.example.com";

	static final String DUNG = "dung@demo.example.com";

	static final String EM = "em@demo.example.com";

	static final String GROUP_A = "Đồ án Công nghệ phần mềm";

	static final String GROUP_B = "Nghiên cứu thị trường";

	private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

	private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);

	private final JdbcClient jdbc;

	private final TransactionTemplate transaction;

	private final PasswordEncoder passwordEncoder;

	private final Clock clock;

	private final DemoSeedProperties properties;

	private final Duration invitationTtl;

	DemoSeeder(JdbcClient jdbc, TransactionTemplate transaction, PasswordEncoder passwordEncoder, Clock clock,
			DemoSeedProperties properties, Duration invitationTtl) {
		this.jdbc = jdbc;
		this.transaction = transaction;
		this.passwordEncoder = passwordEncoder;
		this.clock = clock;
		this.properties = properties;
		this.invitationTtl = invitationTtl;
	}

	@Override
	public void run(ApplicationArguments args) {
		Instant now = this.clock.instant().truncatedTo(ChronoUnit.SECONDS);
		boolean created = Boolean.TRUE.equals(this.transaction.execute((status) -> seed(now)));
		log.info(created ? "Đã tạo bộ dữ liệu mẫu {}" : "Bộ dữ liệu mẫu {} đã được tạo trước đó, bỏ qua", SEED_KEY);
	}

	private boolean seed(Instant now) {
		// Ghi dấu trước: nếu hai backend khởi động cùng lúc thì backend sau chờ ở đây rồi bỏ qua.
		int marked = this.jdbc
			.sql("INSERT INTO demo_seed_history (seed_key, completed_at) VALUES (?, ?) ON CONFLICT (seed_key) DO NOTHING")
			.params(SEED_KEY, utc(now))
			.update();
		if (marked == 0) {
			return false;
		}
		requireEmailsUnused();

		Timeline time = new Timeline(LocalDate.ofInstant(now, VIETNAM_ZONE));
		String passwordHash = this.passwordEncoder.encode(this.properties.password());
		Instant registeredAt = time.at(-30, 8);
		long an = insertUser("Nguyễn Hoài An", AN, passwordHash, registeredAt);
		long binh = insertUser("Trần Quốc Bình", BINH, passwordHash, registeredAt);
		long chi = insertUser("Lê Mai Chi", CHI, passwordHash, registeredAt);
		long dung = insertUser("Phạm Anh Dũng", DUNG, passwordHash, registeredAt);
		insertUser("Hoàng Ngọc Em", EM, passwordHash, registeredAt);

		seedGroupA(time, an, binh, chi, now);
		seedGroupB(time, an, binh, dung);
		return true;
	}

	/** Email mẫu đã có người dùng hoặc đang được mời thì dừng, không nhận nhầm dữ liệu có sẵn thành dữ liệu mẫu. */
	private void requireEmailsUnused() {
		List<String> emails = List.of(AN, BINH, CHI, DUNG, EM);
		List<String> used = this.jdbc.sql("""
				SELECT email FROM users WHERE email IN (:emails)
				UNION
				SELECT invitee_email FROM invitations WHERE invitee_email IN (:emails)
				ORDER BY 1
				""").param("emails", emails).query(String.class).list();
		if (!used.isEmpty()) {
			throw new IllegalStateException("Không tạo được dữ liệu mẫu: các email dành cho bộ mẫu đã có trong CSDL ("
					+ String.join(", ", used) + "). Hãy dùng CSDL demo riêng, xem docs/du-lieu-mau.md");
		}
	}

	private void seedGroupA(Timeline time, long an, long binh, long chi, Instant now) {
		long group = insertGroup(GROUP_A, "Nhóm làm đồ án môn Công nghệ phần mềm", time.at(-28, 9));
		insertMember(group, an, GroupRole.LEADER, time.at(-28, 9));
		insertMember(group, binh, GroupRole.MEMBER, time.at(-27, 9));
		insertMember(group, chi, GroupRole.MEMBER, time.at(-27, 10));

		// 25 tin: nhiều hơn một trang với size=20.
		insertMessages(group, time.at(-2, 19), List.of(
				new Line(an, "Chào cả nhóm, tuần này mình chốt phần báo cáo tiến độ nhé."),
				new Line(binh, "Ok An, mình đang làm phần thiết kế cơ sở dữ liệu."),
				new Line(chi, "Mình đã xong phần khảo sát yêu cầu rồi."),
				new Line(an, "Tuyệt vời, Chi gửi giúp mình bản tóm tắt nhé."),
				new Line(chi, "Có 12 người trả lời khảo sát, đa số cần xem được hạn nhiệm vụ."),
				new Line(chi, "Nhiều bạn cũng muốn bình chọn giờ họp thay vì nhắn qua lại."),
				new Line(binh, "Vậy phần lịch họp nên ưu tiên làm sớm."),
				new Line(an, "Đồng ý, mình đưa vào kế hoạch tuần sau."),
				new Line(binh, "Sơ đồ dữ liệu hiện có bảng nhóm, nhiệm vụ và cuộc họp."),
				new Line(an, "Bình nhớ ghi rõ khóa ngoại giữa các bảng nhé."),
				new Line(binh, "Mình đã ghi trong bản nháp, tối nay mình rà lại."),
				new Line(chi, "Mình có thể giúp vẽ lại sơ đồ cho đẹp hơn."),
				new Line(binh, "Cảm ơn Chi, mình gửi bản nháp cho bạn sau."),
				new Line(an, "Phần báo cáo mình sẽ viết mở đầu và kế hoạch."),
				new Line(chi, "Mình viết phần kết quả khảo sát."),
				new Line(binh, "Mình viết phần thiết kế."),
				new Line(an, "Mọi người dùng chung một mẫu trình bày nhé."),
				new Line(chi, "Cỡ chữ 13, giãn dòng 1.5 đúng không An?"),
				new Line(an, "Đúng rồi, theo mẫu của khoa."),
				new Line(binh, "Khi nào nhóm mình họp để duyệt lần cuối?"),
				new Line(an, "Mình sẽ tạo bình chọn giờ họp, mọi người vào chọn nhé."),
				new Line(chi, "Mình rảnh các buổi chiều."),
				new Line(binh, "Mình cũng chọn buổi chiều cho tiện."),
				new Line(an, "Ok, chốt theo khung giờ được chọn nhiều nhất."),
				new Line(chi, "Cảm ơn cả nhóm!")));

		insertTask(group, "Khảo sát yêu cầu người dùng", "Phỏng vấn và tổng hợp kết quả khảo sát.", time.day(-5),
				TaskStatus.DONE, chi, an, time.at(-20, 9), time.at(-6, 16));
		insertTask(group, "Thiết kế cơ sở dữ liệu", "Vẽ sơ đồ và đặc tả từng bảng.", time.day(2),
				TaskStatus.IN_PROGRESS, binh, an, time.at(-10, 9), time.at(-1, 20));
		insertTask(group, "Viết báo cáo tiến độ tuần", "Tổng hợp phần việc của cả nhóm.", time.day(0), TaskStatus.TODO,
				an, an, time.at(-7, 9), time.at(-7, 9));
		insertTask(group, "Chuẩn bị slide thuyết trình", null, time.day(7), TaskStatus.TODO, an, an, time.at(-3, 9),
				time.at(-3, 9));

		// Đã chốt và đã kết thúc.
		long pastMeeting = insertMeeting(group, an, "Họp phân công công việc", "Chia phần việc cho từng thành viên.",
				time.at(-9, 9), List.of(an, binh, chi));
		long pastMorning = insertSlot(pastMeeting, time.at(-5, 9), time.at(-5, 10));
		long pastAfternoon = insertSlot(pastMeeting, time.at(-4, 14), time.at(-4, 15));
		insertVote(pastMorning, an, time.at(-8, 9));
		insertVote(pastAfternoon, an, time.at(-8, 9));
		insertVote(pastAfternoon, binh, time.at(-8, 10));
		insertVote(pastAfternoon, chi, time.at(-8, 11));
		confirmMeeting(pastMeeting, pastAfternoon, null, time.at(-6, 9));

		// Đang bình chọn: An và Bình đã chọn, Chi chưa; khung giờ thứ hai được nhiều phiếu nhất.
		long votingMeeting = insertMeeting(group, an, "Họp duyệt báo cáo tiến độ", "Đọc lại báo cáo trước khi nộp.",
				time.at(-1, 9), List.of(an, binh, chi));
		long firstSlot = insertSlot(votingMeeting, time.at(3, 9), time.at(3, 10));
		long secondSlot = insertSlot(votingMeeting, time.at(4, 14), time.at(4, 15));
		insertSlot(votingMeeting, time.at(5, 19), time.at(5, 20));
		insertVote(firstSlot, an, time.at(-1, 10));
		insertVote(secondSlot, an, time.at(-1, 10));
		insertVote(secondSlot, binh, time.at(-1, 11));

		insertInvitation(group, an, EM, now);
	}

	private void seedGroupB(Timeline time, long an, long binh, long dung) {
		long group = insertGroup(GROUP_B, "Khảo sát thói quen học nhóm của sinh viên", time.at(-26, 9));
		insertMember(group, binh, GroupRole.LEADER, time.at(-26, 9));
		insertMember(group, an, GroupRole.MEMBER, time.at(-25, 9));
		insertMember(group, dung, GroupRole.MEMBER, time.at(-25, 10));

		insertMessages(group, time.at(-1, 8), List.of(
				new Line(binh, "Chào hai bạn, bảng hỏi đã thu được hơn 100 phiếu."),
				new Line(dung, "Mình đã nhập xong số liệu vào bảng tính."),
				new Line(an, "Mình đang phân tích, hơi trễ hạn một chút."),
				new Line(binh, "Không sao, An cần hỗ trợ gì thì nhắn nhé."),
				new Line(dung, "Mình có thể vẽ biểu đồ giúp An."),
				new Line(an, "Cảm ơn Dũng, mình gửi số liệu trong hôm nay.")));

		insertTask(group, "Nhập số liệu khảo sát", "Nhập phiếu giấy vào bảng tính chung.", time.day(-3),
				TaskStatus.DONE, dung, binh, time.at(-15, 9), time.at(-4, 17));
		insertTask(group, "Phân tích kết quả bảng hỏi", "Thống kê theo khoa và năm học.", time.day(-1),
				TaskStatus.IN_PROGRESS, an, binh, time.at(-10, 9), time.at(-2, 15));
		insertTask(group, "Viết phần kết luận", null, time.day(10), TaskStatus.TODO, an, binh, time.at(-2, 9),
				time.at(-2, 9));
		insertTask(group, "Vẽ biểu đồ minh họa", "Dùng số liệu đã phân tích.", time.day(5), TaskStatus.TODO, dung, binh,
				time.at(-2, 10), time.at(-2, 10));

		// Đã chốt, sắp diễn ra. Liên kết mở trang chủ dịch vụ họp, không trỏ tới phòng họp nào.
		long meeting = insertMeeting(group, binh, "Họp trình bày kết quả khảo sát", "Mỗi người trình bày 10 phút.",
				time.at(-3, 9), List.of(binh, an, dung));
		long morning = insertSlot(meeting, time.at(2, 9), time.at(2, 10));
		long afternoon = insertSlot(meeting, time.at(3, 15), time.at(3, 16));
		insertVote(morning, binh, time.at(-2, 9));
		insertVote(morning, an, time.at(-2, 10));
		insertVote(afternoon, dung, time.at(-2, 11));
		confirmMeeting(meeting, morning, "https://meet.google.com/", time.at(-1, 9));
	}

	private long insertUser(String fullName, String email, String passwordHash, Instant createdAt) {
		return this.jdbc
			.sql("INSERT INTO users (full_name, email, password_hash, created_at) VALUES (?, ?, ?, ?) RETURNING id")
			.params(fullName, User.normalizeEmail(email), passwordHash, utcWithoutZone(createdAt))
			.query(Long.class)
			.single();
	}

	private long insertGroup(String name, String description, Instant createdAt) {
		return this.jdbc.sql("INSERT INTO work_groups (name, description, created_at) VALUES (?, ?, ?) RETURNING id")
			.params(name, description, utcWithoutZone(createdAt))
			.query(Long.class)
			.single();
	}

	private void insertMember(long groupId, long userId, GroupRole role, Instant joinedAt) {
		this.jdbc.sql("INSERT INTO group_members (group_id, user_id, role, joined_at) VALUES (?, ?, ?, ?)")
			.params(groupId, userId, role.name(), utcWithoutZone(joinedAt))
			.update();
	}

	/** Các tin cách nhau 2 phút, bắt đầu từ {@code firstSentAt}. */
	private void insertMessages(long groupId, Instant firstSentAt, List<Line> lines) {
		Instant sentAt = firstSentAt;
		for (Line line : lines) {
			this.jdbc.sql("INSERT INTO messages (group_id, sender_id, content, created_at) VALUES (?, ?, ?, ?)")
				.params(groupId, line.senderId(), line.content(), utc(sentAt))
				.update();
			sentAt = sentAt.plus(2, ChronoUnit.MINUTES);
		}
	}

	private void insertTask(long groupId, String title, String description, LocalDate dueDate, TaskStatus status,
			long assigneeId, long creatorId, Instant createdAt, Instant updatedAt) {
		this.jdbc.sql("""
				INSERT INTO tasks (group_id, title, description, due_date, status, assignee_id, creator_id, created_at,
					updated_at)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
				""")
			.params(groupId, title, description, dueDate, status.name(), assigneeId, creatorId, utc(createdAt),
					utc(updatedAt))
			.update();
	}

	private long insertMeeting(long groupId, long creatorId, String title, String description, Instant createdAt,
			List<Long> participantIds) {
		long meetingId = this.jdbc.sql("""
				INSERT INTO meetings (group_id, creator_id, title, description, status, created_at, updated_at)
				VALUES (?, ?, ?, ?, ?, ?, ?)
				RETURNING id
				""")
			.params(groupId, creatorId, title, description, MeetingStatus.VOTING.name(), utc(createdAt),
					utc(createdAt))
			.query(Long.class)
			.single();
		for (long participantId : participantIds) {
			this.jdbc.sql("INSERT INTO meeting_participants (meeting_id, user_id) VALUES (?, ?)")
				.params(meetingId, participantId)
				.update();
		}
		return meetingId;
	}

	private long insertSlot(long meetingId, Instant startTime, Instant endTime) {
		return this.jdbc
			.sql("INSERT INTO meeting_time_slots (meeting_id, start_time, end_time) VALUES (?, ?, ?) RETURNING id")
			.params(meetingId, utc(startTime), utc(endTime))
			.query(Long.class)
			.single();
	}

	private void insertVote(long slotId, long userId, Instant createdAt) {
		this.jdbc.sql("INSERT INTO meeting_votes (slot_id, user_id, created_at) VALUES (?, ?, ?)")
			.params(slotId, userId, utc(createdAt))
			.update();
	}

	private void confirmMeeting(long meetingId, long slotId, String externalLink, Instant confirmedAt) {
		this.jdbc
			.sql("UPDATE meetings SET status = ?, confirmed_slot_id = ?, external_link = ?, updated_at = ? WHERE id = ?")
			.params(MeetingStatus.CONFIRMED.name(), slotId, externalLink, utc(confirmedAt), meetingId)
			.update();
	}

	private void insertInvitation(long groupId, long inviterId, String inviteeEmail, Instant sentAt) {
		this.jdbc.sql("""
				INSERT INTO invitations (group_id, inviter_id, invitee_email, role, status, created_at, expires_at)
				VALUES (?, ?, ?, ?, ?, ?, ?)
				""")
			.params(groupId, inviterId, User.normalizeEmail(inviteeEmail), GroupRole.MEMBER.name(),
					InvitationStatus.PENDING.name(), utc(sentAt), utc(sentAt.plus(this.invitationTtl)))
			.update();
	}

	/** Giá trị cho cột {@code TIMESTAMPTZ}. */
	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

	/** Giá trị cho cột {@code TIMESTAMP} của ba bảng đầu tiên, lưu giờ UTC như {@code User.createdAt}. */
	private static LocalDateTime utcWithoutZone(Instant instant) {
		return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	private record Line(long senderId, String content) {
	}

	/** Các mốc tương đối so với ngày hiện tại ở Việt Nam. */
	private record Timeline(LocalDate today) {

		LocalDate day(int offset) {
			return this.today.plusDays(offset);
		}

		/** {@code hour} giờ đúng, giờ Việt Nam, của ngày cách hôm nay {@code dayOffset} ngày. */
		Instant at(int dayOffset, int hour) {
			return day(dayOffset).atTime(LocalTime.of(hour, 0)).atZone(VIETNAM_ZONE).toInstant();
		}

	}

}
