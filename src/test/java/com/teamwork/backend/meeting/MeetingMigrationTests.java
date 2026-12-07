package com.teamwork.backend.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.TimeZone;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Kiểm tra cấu trúc cột, index và ràng buộc ở mức PostgreSQL 17 cho migration của issue #27.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MeetingMigrationTests {

	private static final TimeZone TEST_TIME_ZONE = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");

	private static TimeZone originalTimeZone;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private MeetingRepository meetingRepository;

	@Autowired
	private MeetingTimeSlotRepository slotRepository;

	@Autowired
	private MeetingParticipantRepository participantRepository;

	@Autowired
	private MeetingVoteRepository voteRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private UserRepository userRepository;

	private User creator;

	private WorkGroup group;

	@BeforeAll
	static void useNonUtcTimeZone() {
		originalTimeZone = TimeZone.getDefault();
		TimeZone.setDefault(TEST_TIME_ZONE);
	}

	@AfterAll
	static void restoreTimeZone() {
		TimeZone.setDefault(originalTimeZone);
	}

	@BeforeEach
	void setUpUsers() {
		deleteAllData();
		this.creator = this.userRepository.saveAndFlush(new User("Nguyễn Văn A", "a@example.com", "$2a$10$hash"));
		this.group = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm kiểm thử", null));
	}

	@AfterEach
	void cleanUp() {
		deleteAllData();
	}

	private void deleteAllData() {
		this.voteRepository.deleteAllInBatch();
		this.meetingRepository.deleteAllInBatch();
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	@Test
	void createsExpectedColumnTypesAndIndexes() {
		for (String table : new String[] { "meetings", "meeting_participants", "meeting_time_slots",
				"meeting_votes" }) {
			Boolean exists = this.jdbcTemplate.queryForObject(
					"SELECT EXISTS (SELECT 1 FROM information_schema.tables WHERE table_name = ?)", Boolean.class,
					table);
			assertThat(exists).as("Bảng %s phải tồn tại", table).isTrue();
		}

		String descriptionType = this.jdbcTemplate.queryForObject(
				"SELECT data_type FROM information_schema.columns WHERE table_name = 'meetings' AND column_name = 'description'",
				String.class);
		assertThat(descriptionType).isEqualTo("text");

		for (String[] col : new String[][] { { "meetings", "created_at" }, { "meetings", "updated_at" },
				{ "meeting_time_slots", "start_time" }, { "meeting_time_slots", "end_time" },
				{ "meeting_votes", "created_at" } }) {
			String dataType = this.jdbcTemplate.queryForObject(
					"SELECT data_type FROM information_schema.columns WHERE table_name = ? AND column_name = ?",
					String.class, col[0], col[1]);
			assertThat(dataType).as("%s.%s phải có kiểu TIMESTAMPTZ", col[0], col[1])
				.isEqualTo("timestamp with time zone");
		}

		List<String> indexes = this.jdbcTemplate.queryForList(
				"SELECT indexname FROM pg_indexes WHERE tablename IN ('meetings', 'meeting_participants', 'meeting_votes')",
				String.class);
		assertThat(indexes).contains("idx_meetings_group_status", "idx_meeting_participants_user_id",
				"idx_meeting_votes_user_id");
	}

	@Test
	void enforcesCheckUniqueAndForeignKeyConstraints() {
		Instant now = Instant.parse("2026-11-28T07:00:00Z");
		Instant start = now.plus(1, ChronoUnit.HOURS);
		Instant end = now.plus(2, ChronoUnit.HOURS);

		Meeting meeting1 = this.meetingRepository
			.saveAndFlush(new Meeting(this.group.getId(), this.creator.getId(), "Họp 1", null, null, now));
		Meeting meeting2 = this.meetingRepository
			.saveAndFlush(new Meeting(this.group.getId(), this.creator.getId(), "Họp 2", null, null, now));

		// Tạo cuộc họp với group_id không tồn tại bị khóa ngoại tới work_groups chặn
		assertThatThrownBy(() -> this.meetingRepository.saveAndFlush(
				new Meeting(this.group.getId() + 9999L, this.creator.getId(), "Họp lỗi FK", null, null, now)))
			.isInstanceOf(DataIntegrityViolationException.class);

		MeetingTimeSlot slot1 = this.slotRepository.saveAndFlush(new MeetingTimeSlot(meeting1.getId(), start, end));

		// Trạng thái không hợp lệ bị chk_meetings_status chặn
		assertThatThrownBy(() -> this.jdbcTemplate.update(
				"UPDATE meetings SET status = 'CANCELLED' WHERE id = ?", meeting1.getId()))
			.isInstanceOf(DataIntegrityViolationException.class);

		// Đang VOTING nhưng gán confirmed_slot_id bị chk_meetings_confirmed_slot chặn
		assertThatThrownBy(() -> this.jdbcTemplate.update(
				"UPDATE meetings SET confirmed_slot_id = ? WHERE id = ?", slot1.getId(), meeting1.getId()))
			.isInstanceOf(DataIntegrityViolationException.class);

		// start_time >= end_time bị chk_meeting_time_slots_range chặn
		assertThatThrownBy(() -> this.jdbcTemplate.update(
				"INSERT INTO meeting_time_slots (meeting_id, start_time, end_time) VALUES (?, ?, ?)",
				meeting1.getId(), Timestamp.from(end), Timestamp.from(start)))
			.isInstanceOf(DataIntegrityViolationException.class);

		// Trùng (meeting_id, start_time, end_time) bị uq_meeting_time_slots_meeting_range chặn
		assertThatThrownBy(() -> this.slotRepository.saveAndFlush(new MeetingTimeSlot(meeting1.getId(), start, end)))
			.isInstanceOf(DataIntegrityViolationException.class)
			.cause()
			.isInstanceOfSatisfying(ConstraintViolationException.class, (ex) -> assertThat(ex.getConstraintName())
				.isEqualTo(MeetingTimeSlot.UNIQUE_MEETING_RANGE_CONSTRAINT));

		// Chốt meeting2 bằng slot thuộc meeting1 bị fk_meetings_confirmed_slot chặn
		assertThatThrownBy(() -> this.jdbcTemplate.update(
				"UPDATE meetings SET status = 'CONFIRMED', confirmed_slot_id = ? WHERE id = ?", slot1.getId(),
				meeting2.getId()))
			.isInstanceOf(DataIntegrityViolationException.class);

		// Trùng participant bị uq_meeting_participants_meeting_user chặn
		this.participantRepository.saveAndFlush(new MeetingParticipant(meeting1.getId(), this.creator.getId()));
		assertThatThrownBy(() -> this.participantRepository
			.saveAndFlush(new MeetingParticipant(meeting1.getId(), this.creator.getId())))
			.isInstanceOf(DataIntegrityViolationException.class)
			.cause()
			.isInstanceOfSatisfying(ConstraintViolationException.class, (ex) -> assertThat(ex.getConstraintName())
				.isEqualTo(MeetingParticipant.UNIQUE_MEETING_USER_CONSTRAINT));

		// Chốt meeting1 bằng chính slot1 rồi xóa meeting1: nhờ DEFERRABLE INITIALLY DEFERRED nên cascade sạch
		this.jdbcTemplate.update("UPDATE meetings SET status = 'CONFIRMED', confirmed_slot_id = ? WHERE id = ?",
				slot1.getId(), meeting1.getId());
		this.meetingRepository.deleteById(meeting1.getId());
		this.meetingRepository.flush();

		assertThat(this.meetingRepository.findById(meeting1.getId())).isEmpty();
		assertThat(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(meeting1.getId())).isEmpty();
		assertThat(this.participantRepository.findByMeetingId(meeting1.getId())).isEmpty();

		// Xóa nhóm có cuộc họp CONFIRMED phải cascade sạch meetings, meeting_time_slots và meeting_participants
		WorkGroup groupToDelete = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm xóa cascade", null));
		Meeting cascadedMeeting = this.meetingRepository
			.saveAndFlush(new Meeting(groupToDelete.getId(), this.creator.getId(), "Họp cascade", null, null, now));
		MeetingTimeSlot cascadedSlot = this.slotRepository
			.saveAndFlush(new MeetingTimeSlot(cascadedMeeting.getId(), start, end));
		this.participantRepository
			.saveAndFlush(new MeetingParticipant(cascadedMeeting.getId(), this.creator.getId()));
		this.jdbcTemplate.update("UPDATE meetings SET status = 'CONFIRMED', confirmed_slot_id = ? WHERE id = ?",
				cascadedSlot.getId(), cascadedMeeting.getId());

		this.workGroupRepository.deleteById(groupToDelete.getId());
		this.workGroupRepository.flush();

		assertThat(this.meetingRepository.findById(cascadedMeeting.getId())).isEmpty();
		assertThat(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(cascadedMeeting.getId()))
			.isEmpty();
		assertThat(this.participantRepository.findByMeetingId(cascadedMeeting.getId())).isEmpty();
	}

	@Test
	void enforcesMeetingVoteUniqueAndForeignKeyConstraintsAndCascadeDeletes() {
		Instant now = Instant.parse("2026-11-28T07:00:00Z");
		Instant start = now.plus(1, ChronoUnit.HOURS);
		Instant end = now.plus(2, ChronoUnit.HOURS);

		Meeting meeting = this.meetingRepository
			.saveAndFlush(new Meeting(this.group.getId(), this.creator.getId(), "Họp bình chọn", null, null, now));
		MeetingTimeSlot slot = this.slotRepository.saveAndFlush(new MeetingTimeSlot(meeting.getId(), start, end));

		this.voteRepository.saveAndFlush(new MeetingVote(slot.getId(), this.creator.getId(), now));

		// Trùng (slot_id, user_id) bị uq_meeting_votes_slot_user chặn
		assertThatThrownBy(() -> this.voteRepository
			.saveAndFlush(new MeetingVote(slot.getId(), this.creator.getId(), now)))
			.isInstanceOf(DataIntegrityViolationException.class)
			.cause()
			.isInstanceOfSatisfying(ConstraintViolationException.class, (ex) -> assertThat(ex.getConstraintName())
				.isEqualTo(MeetingVote.UNIQUE_SLOT_USER_CONSTRAINT));

		// slot_id không tồn tại bị khóa ngoại chặn
		assertThatThrownBy(() -> this.voteRepository
			.saveAndFlush(new MeetingVote(slot.getId() + 9999L, this.creator.getId(), now)))
			.isInstanceOf(DataIntegrityViolationException.class);

		// user_id không tồn tại bị khóa ngoại chặn
		assertThatThrownBy(() -> this.voteRepository
			.saveAndFlush(new MeetingVote(slot.getId(), this.creator.getId() + 9999L, now)))
			.isInstanceOf(DataIntegrityViolationException.class);

		// Xóa cuộc họp phải cascade sạch meeting_votes
		this.meetingRepository.deleteById(meeting.getId());
		this.meetingRepository.flush();
		assertThat(this.voteRepository.findByUserIdAndSlotIdIn(this.creator.getId(), List.of(slot.getId()))).isEmpty();

		// Xóa nhóm chứa cuộc họp có phiếu bầu phải cascade sạch meeting_votes
		WorkGroup groupToDelete = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm xóa phiếu", null));
		Meeting cascadedMeeting = this.meetingRepository
			.saveAndFlush(new Meeting(groupToDelete.getId(), this.creator.getId(), "Họp cascade phiếu", null, null,
					now));
		MeetingTimeSlot cascadedSlot = this.slotRepository
			.saveAndFlush(new MeetingTimeSlot(cascadedMeeting.getId(), start, end));
		this.voteRepository.saveAndFlush(new MeetingVote(cascadedSlot.getId(), this.creator.getId(), now));

		this.workGroupRepository.deleteById(groupToDelete.getId());
		this.workGroupRepository.flush();
		assertThat(this.voteRepository.findByUserIdAndSlotIdIn(this.creator.getId(), List.of(cascadedSlot.getId())))
			.isEmpty();
	}

}
