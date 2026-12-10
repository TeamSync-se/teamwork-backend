package com.teamwork.backend.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.meeting.port.MeetingConfirmedEvent;
import com.teamwork.backend.meeting.port.MeetingInvitedEvent;
import com.teamwork.backend.meeting.port.MeetingNotificationPort;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Chốt lịch họp chính thức ({@code POST /api/groups/{groupId}/meetings/{meetingId}/confirm}, UC15, #30)
 * với PostgreSQL 17 qua Testcontainers và cấu hình Spring Security thật của ứng dụng.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, MeetingConfirmControllerTests.FakePortsConfig.class })
class MeetingConfirmControllerTests {

	private static final TimeZone TEST_TIME_ZONE = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");

	private static final Instant CREATED_TIME = Instant.parse("2026-11-26T07:00:00Z");

	private static final Instant CONFIRM_TIME = Instant.parse("2026-11-26T09:15:00Z");

	private static final String ISO_UTC_SECONDS = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z";

	private static TimeZone originalTimeZone;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtTokenService jwtTokenService;

	@Autowired
	private JwtEncoder jwtEncoder;

	@Autowired
	private MeetingRepository meetingRepository;

	@Autowired
	private MeetingTimeSlotRepository slotRepository;

	@Autowired
	private MeetingParticipantRepository participantRepository;

	@MockitoSpyBean
	private GroupAccessService groupAccessService;

	@Autowired
	private MeetingVoteRepository voteRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private MutableClock testClock;

	@Autowired
	private RecordingNotificationAdapter notifications;

	private User leader;

	private User memberAn;

	private User memberBinh;

	private User uninvitedMember;

	private User leaderB;

	private User outsider;

	private long groupAId;

	private long groupBId;

	private long meetingId;

	private long slotEarlierId;

	private long slotLaterId;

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
	void setUp() {
		reset(this.groupAccessService);
		deleteAllData();
		this.testClock.setInstant(CONFIRM_TIME);
		this.notifications.reset();

		this.leader = this.userRepository.saveAndFlush(new User("Nguyễn Minh Tuấn", "tuan@example.com", "$2a$10$hash"));
		this.memberAn = this.userRepository.saveAndFlush(new User("Lê Hoàng An", "an@example.com", "$2a$10$hash"));
		this.memberBinh = this.userRepository.saveAndFlush(new User("Trần Thái Bình", "binh@example.com", "$2a$10$hash"));
		this.uninvitedMember = this.userRepository
			.saveAndFlush(new User("Phạm Quỳnh Chi", "chi@example.com", "$2a$10$hash"));
		this.leaderB = this.userRepository.saveAndFlush(new User("Phạm Văn Dũng", "dung@example.com", "$2a$10$hash"));
		this.outsider = this.userRepository.saveAndFlush(new User("Người Ngoài Nhóm", "ngoai@example.com", "$2a$10$hash"));

		WorkGroup groupA = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm A", "Nhóm chính"));
		WorkGroup groupB = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm B", "Nhóm khác"));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.leader, GroupRole.LEADER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.memberAn, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.memberBinh, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.uninvitedMember, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupB, this.leaderB, GroupRole.LEADER));
		this.groupAId = groupA.getId();
		this.groupBId = groupB.getId();

		// Cuộc họp mặc định do memberAn (MEMBER) tạo, đã có externalLink ban đầu
		Meeting meeting = this.meetingRepository.saveAndFlush(new Meeting(this.groupAId, this.memberAn.getId(),
				"Họp kiểm tra tiến độ sprint 2", "Rà soát API", "https://meet.google.com/initial-room", CREATED_TIME));
		this.meetingId = meeting.getId();

		MeetingTimeSlot earlierSlot = this.slotRepository.saveAndFlush(new MeetingTimeSlot(this.meetingId,
				Instant.parse("2026-11-28T02:00:00Z"), Instant.parse("2026-11-28T03:00:00Z")));
		MeetingTimeSlot laterSlot = this.slotRepository.saveAndFlush(new MeetingTimeSlot(this.meetingId,
				Instant.parse("2026-11-28T07:00:00Z"), Instant.parse("2026-11-28T08:00:00Z")));
		this.slotEarlierId = earlierSlot.getId();
		this.slotLaterId = laterSlot.getId();

		// LEADER không nằm trong danh sách mời để kiểm chứng trường hợp leader chốt thay creator
		this.participantRepository.saveAllAndFlush(List.of(
				new MeetingParticipant(this.meetingId, this.memberAn.getId()),
				new MeetingParticipant(this.meetingId, this.memberBinh.getId())));
	}

	@AfterEach
	void cleanUp() {
		reset(this.groupAccessService);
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
	void creatorCanConfirmMeetingReturnsFullDetailBlocksFurtherVotesAndNotifiesActiveParticipants() throws Exception {
		// Tạo phiếu bầu cho slotEarlier để kiểm chứng vẫn chốt được slotLater dù slotLater chưa có phiếu (QĐ07)
		this.voteRepository.saveAndFlush(new MeetingVote(this.slotEarlierId, this.memberAn.getId(), CREATED_TIME));

		String body = """
				{
				  "confirmedSlotId": %d,
				  "externalLink": "  https://meet.google.com/cnpm-progress-sync  "
				}
				""".formatted(this.slotLaterId);

		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.memberAn, body))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.*", hasSize(16)))
			.andExpect(jsonPath("$.id").value(this.meetingId))
			.andExpect(jsonPath("$.groupId").value(this.groupAId))
			.andExpect(jsonPath("$.title").value("Họp kiểm tra tiến độ sprint 2"))
			.andExpect(jsonPath("$.description").value("Rà soát API"))
			.andExpect(jsonPath("$.externalLink").value("https://meet.google.com/cnpm-progress-sync"))
			.andExpect(jsonPath("$.status").value("CONFIRMED"))
			.andExpect(jsonPath("$.confirmedSlotId").value(this.slotLaterId))
			.andExpect(jsonPath("$.confirmedStartTime").value("2026-11-28T07:00:00Z"))
			.andExpect(jsonPath("$.confirmedEndTime").value("2026-11-28T08:00:00Z"))
			.andExpect(jsonPath("$.creator.id").value(this.memberAn.getId()))
			.andExpect(jsonPath("$.creator.fullName").value("Lê Hoàng An"))
			.andExpect(jsonPath("$.isInvited").value(true))
			.andExpect(jsonPath("$.totalInvited").value(2))
			.andExpect(jsonPath("$.participants", hasSize(2)))
			.andExpect(jsonPath("$.participants[0].id").value(this.memberAn.getId()))
			.andExpect(jsonPath("$.participants[1].id").value(this.memberBinh.getId()))
			.andExpect(jsonPath("$.timeSlots", hasSize(2)))
			.andExpect(jsonPath("$.timeSlots[0].id").value(this.slotEarlierId))
			.andExpect(jsonPath("$.timeSlots[1].id").value(this.slotLaterId))
			.andExpect(jsonPath("$.createdAt").value("2026-11-26T07:00:00Z"))
			.andExpect(jsonPath("$.updatedAt").value("2026-11-26T09:15:00Z"))
			.andExpect(jsonPath("$.updatedAt", matchesPattern(ISO_UTC_SECONDS)));

		Meeting persisted = this.meetingRepository.findById(this.meetingId).orElseThrow();
		assertThat(persisted.getStatus()).isEqualTo(MeetingStatus.CONFIRMED);
		assertThat(persisted.getConfirmedSlotId()).isEqualTo(this.slotLaterId);
		assertThat(persisted.getExternalLink()).isEqualTo("https://meet.google.com/cnpm-progress-sync");

		String storedUpdatedAt = this.jdbcTemplate.queryForObject(
				"SELECT to_char(updated_at AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') FROM meetings WHERE id = ?",
				String.class, this.meetingId);
		assertThat(storedUpdatedAt).isEqualTo("2026-11-26T09:15:00Z");

		// Thông báo sau commit gửi đúng cho thành viên mời còn trong nhóm, trừ người thao tác
		assertThat(this.notifications.confirmedEvents()).hasSize(1);
		MeetingConfirmedEvent event = this.notifications.confirmedEvents().getFirst();
		assertThat(event.meetingId()).isEqualTo(this.meetingId);
		assertThat(event.groupId()).isEqualTo(this.groupAId);
		assertThat(event.confirmedSlotId()).isEqualTo(this.slotLaterId);
		assertThat(event.confirmedByUserId()).isEqualTo(this.memberAn.getId());
		assertThat(event.recipientUserIds()).containsExactly(this.memberBinh.getId());

		// Chốt lần hai -> 409 MEETING_ALREADY_CONFIRMED, không đổi dữ liệu và không phát thêm sự kiện
		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.leader,
				"{\"confirmedSlotId\":%d,\"externalLink\":\"https://meet.google.com/other\"}".formatted(this.slotEarlierId)))
			.andExpect(status().isConflict())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("MEETING_ALREADY_CONFIRMED"))
			.andExpect(jsonPath("$.errors").doesNotExist());
		assertThat(this.notifications.confirmedEvents()).hasSize(1);
		assertThat(this.meetingRepository.findById(this.meetingId).orElseThrow().getConfirmedSlotId())
			.isEqualTo(this.slotLaterId);

		// Bình chọn sau khi chốt -> 409 MEETING_ALREADY_CONFIRMED
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberBinh,
				"{\"selectedSlotIds\":[%d]}".formatted(this.slotEarlierId)))
			.andExpect(status().isConflict())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("MEETING_ALREADY_CONFIRMED"))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void leaderNotCreatorCanConfirmEvenWhenCreatorLeftAndSlotHasNoVotesOrIsInProgress() throws Exception {
		// Creator (memberAn) bị loại khỏi nhóm; thêm uninvitedMember vào participants để giữ có người nhận
		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.groupAId, this.memberAn.getId());
		this.participantRepository.saveAndFlush(new MeetingParticipant(this.meetingId, this.uninvitedMember.getId()));
		// Đặt đồng hồ vào giữa slotEarlier (startTime < now < endTime) -> khung đang diễn ra vẫn hợp lệ
		this.testClock.setInstant(Instant.parse("2026-11-28T02:30:00Z"));

		String body = "{\"confirmedSlotId\":%d}".formatted(this.slotEarlierId);
		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.leader, body))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CONFIRMED"))
			.andExpect(jsonPath("$.confirmedSlotId").value(this.slotEarlierId))
			.andExpect(jsonPath("$.confirmedStartTime").value("2026-11-28T02:00:00Z"))
			.andExpect(jsonPath("$.confirmedEndTime").value("2026-11-28T03:00:00Z"))
			.andExpect(jsonPath("$.externalLink").value("https://meet.google.com/initial-room"))
			.andExpect(jsonPath("$.creator.id").value(this.memberAn.getId()))
			.andExpect(jsonPath("$.creator.fullName").value("Lê Hoàng An"))
			.andExpect(jsonPath("$.isInvited").value(false))
			.andExpect(jsonPath("$.totalInvited").value(2))
			.andExpect(jsonPath("$.participants", hasSize(2)))
			.andExpect(jsonPath("$.participants[0].id").value(this.uninvitedMember.getId()))
			.andExpect(jsonPath("$.participants[1].id").value(this.memberBinh.getId()));

		// Chỉ gửi thông báo cho các thành viên còn thuộc nhóm (không gửi cho creator đã rời nhóm hoặc chính leader)
		assertThat(this.notifications.confirmedEvents()).hasSize(1);
		assertThat(this.notifications.confirmedEvents().getFirst().recipientUserIds())
			.containsExactlyInAnyOrder(this.memberBinh.getId(), this.uninvitedMember.getId());
	}

	@Test
	void externalLinkRulesPreserveClearAndOverwriteAtMaxLength() throws Exception {
		// 1. Cuộc họp ban đầu không có link, chốt không truyền externalLink -> giữ null
		Meeting noLinkMeeting = createVotingMeeting(null);
		long noLinkSlotId = getFirstSlotId(noLinkMeeting.getId());
		this.mockMvc.perform(postConfirm(this.groupAId, noLinkMeeting.getId(), this.leader,
				"{\"confirmedSlotId\":%d}".formatted(noLinkSlotId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.externalLink").value(nullValue()));
		assertThat(this.meetingRepository.findById(noLinkMeeting.getId()).orElseThrow().getExternalLink()).isNull();

		// 2. Cuộc họp có link sẵn, gửi externalLink: null -> giữ nguyên link cũ
		Meeting keepLinkMeeting = createVotingMeeting("https://meet.google.com/keep-me");
		long keepLinkSlotId = getFirstSlotId(keepLinkMeeting.getId());
		this.mockMvc.perform(postConfirm(this.groupAId, keepLinkMeeting.getId(), this.leader,
				"{\"confirmedSlotId\":%d,\"externalLink\":null}".formatted(keepLinkSlotId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.externalLink").value("https://meet.google.com/keep-me"));
		assertThat(this.meetingRepository.findById(keepLinkMeeting.getId()).orElseThrow().getExternalLink())
			.isEqualTo("https://meet.google.com/keep-me");

		// 3. Cuộc họp có link sẵn, gửi chuỗi rỗng "" hoặc chỉ khoảng trắng -> xóa thành null
		Meeting emptyLinkMeeting = createVotingMeeting("https://meet.google.com/clear-empty");
		long emptyLinkSlotId = getFirstSlotId(emptyLinkMeeting.getId());
		this.mockMvc.perform(postConfirm(this.groupAId, emptyLinkMeeting.getId(), this.leader,
				"{\"confirmedSlotId\":%d,\"externalLink\":\"\"}".formatted(emptyLinkSlotId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.externalLink").value(nullValue()));
		assertThat(this.meetingRepository.findById(emptyLinkMeeting.getId()).orElseThrow().getExternalLink()).isNull();

		Meeting blankLinkMeeting = createVotingMeeting("https://meet.google.com/clear-blank");
		long blankLinkSlotId = getFirstSlotId(blankLinkMeeting.getId());
		this.mockMvc.perform(postConfirm(this.groupAId, blankLinkMeeting.getId(), this.leader,
				"{\"confirmedSlotId\":%d,\"externalLink\":\"   \"}".formatted(blankLinkSlotId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.externalLink").value(nullValue()));
		assertThat(this.meetingRepository.findById(blankLinkMeeting.getId()).orElseThrow().getExternalLink()).isNull();

		// 4. Cuộc họp có link sẵn, gửi URL mới đúng biên 500 ký tự kèm khoảng trắng đầu cuối -> trim và ghi đè
		Meeting maxLinkMeeting = createVotingMeeting("https://meet.google.com/old-room");
		long maxLinkSlotId = getFirstSlotId(maxLinkMeeting.getId());
		String maxExternalLink = "https://meet.google.com/" + "a".repeat(476);
		this.mockMvc.perform(postConfirm(this.groupAId, maxLinkMeeting.getId(), this.leader,
				"{\"confirmedSlotId\":%d,\"externalLink\":\"  %s  \"}".formatted(maxLinkSlotId, maxExternalLink)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.externalLink").value(maxExternalLink));
		assertThat(this.meetingRepository.findById(maxLinkMeeting.getId()).orElseThrow().getExternalLink())
			.isEqualTo(maxExternalLink);
	}

	@Test
	void rejectsInvalidSlotSelectionAndExpiredTimeSlotsControlledByClock() throws Exception {
		// Slot không tồn tại -> 400 INVALID_SLOT_SELECTION
		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.memberAn,
				"{\"confirmedSlotId\":999999}"))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("INVALID_SLOT_SELECTION"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// Slot thuộc cuộc họp khác trong cùng nhóm -> 400 INVALID_SLOT_SELECTION
		Meeting otherMeeting = createVotingMeeting(null);
		long otherSlotId = getFirstSlotId(otherMeeting.getId());
		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.memberAn,
				"{\"confirmedSlotId\":%d}".formatted(otherSlotId)))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("INVALID_SLOT_SELECTION"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// Khung giờ có endTime == hiện tại -> 400 INVALID_TIME_SLOT
		this.testClock.setInstant(Instant.parse("2026-11-28T03:00:00Z"));
		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.memberAn,
				"{\"confirmedSlotId\":%d}".formatted(this.slotEarlierId)))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("INVALID_TIME_SLOT"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// Khung giờ có endTime < hiện tại -> 400 INVALID_TIME_SLOT
		this.testClock.setInstant(Instant.parse("2026-11-28T03:00:01Z"));
		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.memberAn,
				"{\"confirmedSlotId\":%d}".formatted(this.slotEarlierId)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_TIME_SLOT"));

		assertThat(this.meetingRepository.findById(this.meetingId).orElseThrow().getStatus())
			.isEqualTo(MeetingStatus.VOTING);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("validationErrorPayloads")
	void returns400ValidationErrorWhenPayloadInvalid(String scenario, String body, String expectedField)
			throws Exception {
		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.leader, body))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[0].field").value(expectedField));
	}

	static Stream<Arguments> validationErrorPayloads() {
		return Stream.of(
				arguments("thiếu confirmedSlotId", "{}", "confirmedSlotId"),
				arguments("confirmedSlotId là null", "{\"confirmedSlotId\":null}", "confirmedSlotId"),
				arguments("externalLink sai scheme", "{\"confirmedSlotId\":1,\"externalLink\":\"ftp://meet.google.com/abc\"}",
						"externalLink"),
				arguments("externalLink không có host", "{\"confirmedSlotId\":1,\"externalLink\":\"https://\"}",
						"externalLink"),
				arguments("externalLink quá 500 ký tự",
						"{\"confirmedSlotId\":1,\"externalLink\":\"https://example.com/" + "a".repeat(490) + "\"}",
						"externalLink"));
	}

	@Test
	void returns400BadRequestForMalformedJsonWrongTypesAndNonNumericPathVariables() throws Exception {
		for (String badBody : List.of("{khong-phai-json", "{\"confirmedSlotId\":\"102\"}",
				"{\"confirmedSlotId\":102.5}", "{\"confirmedSlotId\":true}", "{\"confirmedSlotId\":[102]}",
				"{\"confirmedSlotId\":102,\"externalLink\":123}",
				"{\"confirmedSlotId\":102,\"externalLink\":true}",
				"{\"confirmedSlotId\":102,\"externalLink\":[]}")) {
			this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.leader, badBody))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
				.andExpect(jsonPath("$.errors").doesNotExist());
		}

		String validBody = "{\"confirmedSlotId\":%d}".formatted(this.slotEarlierId);
		this.mockMvc.perform(post("/api/groups/abc/meetings/{meetingId}/confirm", this.meetingId)
				.header(AUTHORIZATION, bearerTokenOf(this.leader))
				.contentType(MediaType.APPLICATION_JSON)
				.content(validBody))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		this.mockMvc.perform(post("/api/groups/{groupId}/meetings/abc/confirm", this.groupAId)
				.header(AUTHORIZATION, bearerTokenOf(this.leader))
				.contentType(MediaType.APPLICATION_JSON)
				.content(validBody))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void enforcesAuthGroupAccessRoleChecksAndExactErrorOrder() throws Exception {
		String validBody = "{\"confirmedSlotId\":%d}".formatted(this.slotEarlierId);

		// 1. Chưa đăng nhập + sai đường dẫn + JSON hỏng -> 401 UNAUTHORIZED
		this.mockMvc.perform(post("/api/groups/abc/meetings/xyz/confirm")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{khong-phai-json"))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		// Token sai chữ ký -> 401 UNAUTHORIZED
		this.mockMvc.perform(post("/api/groups/{groupId}/meetings/{meetingId}/confirm", this.groupAId, this.meetingId)
				.header(AUTHORIZATION, "Bearer token-khong-hop-le")
				.contentType(MediaType.APPLICATION_JSON)
				.content(validBody))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		// Token hết hạn -> 401 UNAUTHORIZED
		Instant now = Instant.now();
		JwtClaimsSet expiredClaims = JwtClaimsSet.builder()
			.subject(this.leader.getId().toString())
			.issuedAt(now.minus(Duration.ofDays(2)))
			.expiresAt(now.minus(Duration.ofDays(1)))
			.build();
		String expiredToken = this.jwtEncoder
			.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), expiredClaims))
			.getTokenValue();
		this.mockMvc.perform(post("/api/groups/{groupId}/meetings/{meetingId}/confirm", this.groupAId, this.meetingId)
				.header(AUTHORIZATION, "Bearer " + expiredToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content(validBody))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		// 2. Người ngoài nhóm gửi JSON hỏng hoặc payload vi phạm @Valid -> ưu tiên 400 trước 404
		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.outsider, "{khong-phai-json"))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.outsider, "{}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		// 3. Người ngoài nhóm / thành viên nhóm khác / meeting nhóm khác / meeting không tồn tại -> 404 NOT_FOUND
		String outsiderRes = this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.outsider, validBody))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(outsiderRes).doesNotContain("Nhóm A");

		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.leaderB, validBody))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		Meeting meetingB = this.meetingRepository.saveAndFlush(
				new Meeting(this.groupBId, this.leaderB.getId(), "Họp nhóm B", null, null, CREATED_TIME));
		MeetingTimeSlot slotB = this.slotRepository.saveAndFlush(new MeetingTimeSlot(meetingB.getId(),
				Instant.parse("2026-11-28T02:00:00Z"), Instant.parse("2026-11-28T03:00:00Z")));
		this.mockMvc.perform(postConfirm(this.groupAId, meetingB.getId(), this.leader,
				"{\"confirmedSlotId\":%d}".formatted(slotB.getId())))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		this.mockMvc.perform(postConfirm(this.groupAId, meetingB.getId() + 9999L, this.leader, validBody))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		// 4. Thành viên thường không phải creator (dù được mời hay không) -> 403 FORBIDDEN (kể cả khi slot không tồn tại)
		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.memberBinh, "{\"confirmedSlotId\":999999}"))
			.andExpect(status().isForbidden())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("FORBIDDEN"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.uninvitedMember, validBody))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		// 5. Creator bị xóa khỏi group_members -> 404 NOT_FOUND; LEADER chốt -> CONFIRMED;
		// sau đó memberBinh gọi chốt (khi đã CONFIRMED) -> vẫn ưu tiên 403 FORBIDDEN trước 409;
		// còn LEADER gọi với slot không tồn tại & đã hết hạn -> ưu tiên 409 MEETING_ALREADY_CONFIRMED trước 400
		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.groupAId, this.memberAn.getId());
		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.memberAn, validBody))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.leader, validBody))
			.andExpect(status().isOk());

		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.memberBinh, validBody))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.leader, "{\"confirmedSlotId\":999999}"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MEETING_ALREADY_CONFIRMED"));

		// 6. Đang VOTING: slot không hợp lệ đồng thời với đồng hồ đã quá hạn -> ưu tiên 400 INVALID_SLOT_SELECTION
		Meeting votingMeeting = createVotingMeeting(null);
		this.testClock.setInstant(Instant.parse("2026-12-01T00:00:00Z"));
		this.mockMvc.perform(postConfirm(this.groupAId, votingMeeting.getId(), this.leader,
				"{\"confirmedSlotId\":999999}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_SLOT_SELECTION"));
	}

	@Test
	void notificationFailureDoesNotBreakConfirmAndRollbackDoesNotPublishEvent() throws Exception {
		// Lỗi thông báo sau commit -> chốt lịch vẫn 200 OK và lưu CONFIRMED
		this.notifications.throwOnNextCalls(true);
		this.mockMvc.perform(postConfirm(this.groupAId, this.meetingId, this.memberAn,
				"{\"confirmedSlotId\":%d}".formatted(this.slotEarlierId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CONFIRMED"));
		assertThat(this.meetingRepository.findById(this.meetingId).orElseThrow().getStatus())
			.isEqualTo(MeetingStatus.CONFIRMED);

		// Lỗi xảy ra trong giao dịch trước khi commit -> rollback toàn bộ và không phát sự kiện thông báo
		this.notifications.reset();
		Meeting secondMeeting = createVotingMeeting("https://meet.google.com/rollback-test");
		long secondSlotId = getFirstSlotId(secondMeeting.getId());
		doThrow(new IllegalStateException("Lỗi giả lập trong giao dịch")).when(this.groupAccessService)
			.filterMemberIds(eq(this.groupAId), any());
		try {
			this.mockMvc.perform(postConfirm(this.groupAId, secondMeeting.getId(), this.leader,
					"{\"confirmedSlotId\":%d,\"externalLink\":\"https://meet.google.com/should-rollback\"}"
						.formatted(secondSlotId)))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
		}
		finally {
			reset(this.groupAccessService);
		}

		Meeting unchanged = this.meetingRepository.findById(secondMeeting.getId()).orElseThrow();
		assertThat(unchanged.getStatus()).isEqualTo(MeetingStatus.VOTING);
		assertThat(unchanged.getConfirmedSlotId()).isNull();
		assertThat(unchanged.getExternalLink()).isEqualTo("https://meet.google.com/rollback-test");
		assertThat(this.notifications.confirmedEvents()).isEmpty();
	}

	@Test
	void concurrentConfirmRequestsSerializeViaRowLockAndOnlyOneSucceeds() throws Exception {
		// Phần 1: kiểm chứng xác định hai request confirm tranh chấp khóa dòng qua pg_locks
		CountDownLatch firstHoldingLock = new CountDownLatch(1);
		CountDownLatch secondDispatched = new CountDownLatch(1);
		AtomicBoolean pausedOnce = new AtomicBoolean(false);
		doAnswer((invocation) -> {
			if (pausedOnce.compareAndSet(false, true)) {
				firstHoldingLock.countDown();
				if (!secondDispatched.await(5, TimeUnit.SECONDS)) {
					throw new IllegalStateException("Quá thời gian chờ luồng chốt thứ hai bắt đầu");
				}
				if (!awaitMeetingLockWaiter()) {
					throw new IllegalStateException("Quá thời gian chờ luồng chốt thứ hai chạm khóa dòng cuộc họp");
				}
			}
			return invocation.callRealMethod();
		}).when(this.groupAccessService).filterMemberIds(eq(this.groupAId), any());

		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<MvcResult> firstResultFuture = executor.submit(() -> this.mockMvc
				.perform(postConfirm(this.groupAId, this.meetingId, this.memberAn,
						"{\"confirmedSlotId\":%d,\"externalLink\":\"https://meet.google.com/win-1\"}"
							.formatted(this.slotEarlierId)))
				.andReturn());

			Future<MvcResult> secondResultFuture = executor.submit(() -> {
				if (!firstHoldingLock.await(5, TimeUnit.SECONDS)) {
					throw new IllegalStateException("Quá thời gian chờ luồng chốt đầu giữ khóa dòng cuộc họp");
				}
				secondDispatched.countDown();
				return this.mockMvc
					.perform(postConfirm(this.groupAId, this.meetingId, this.leader,
							"{\"confirmedSlotId\":%d,\"externalLink\":\"https://meet.google.com/lose-2\"}"
								.formatted(this.slotLaterId)))
					.andReturn();
			});

			MvcResult firstResult = firstResultFuture.get(15, TimeUnit.SECONDS);
			MvcResult secondResult = secondResultFuture.get(15, TimeUnit.SECONDS);

			assertThat(firstResult.getResponse().getStatus()).isEqualTo(200);
			assertThat(secondResult.getResponse().getStatus()).isEqualTo(409);
			assertThat(secondResult.getResponse().getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
			assertThat(secondResult.getResponse().getContentAsString()).contains("MEETING_ALREADY_CONFIRMED");
			assertThat(this.notifications.confirmedEvents()).hasSize(1);

			Meeting persisted = this.meetingRepository.findById(this.meetingId).orElseThrow();
			assertThat(persisted.getStatus()).isEqualTo(MeetingStatus.CONFIRMED);
			assertThat(persisted.getConfirmedSlotId()).isEqualTo(this.slotEarlierId);
			assertThat(persisted.getExternalLink()).isEqualTo("https://meet.google.com/win-1");
		}
		finally {
			reset(this.groupAccessService);
			executor.shutdownNow();
		}

		// Phần 2: đua tự do nhiều vòng (không tạm dừng spy) -> luôn đúng 1 cái 200 và 1 cái 409
		ExecutorService raceExecutor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 5; round++) {
				this.notifications.reset();
				Meeting raceMeeting = createTwoSlotVotingMeeting();
				List<MeetingTimeSlot> slots = this.slotRepository
					.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(raceMeeting.getId());
				long slot1 = slots.get(0).getId();
				long slot2 = slots.get(1).getId();

				CountDownLatch ready = new CountDownLatch(2);
				CountDownLatch start = new CountDownLatch(1);
				Future<MvcResult> req1 = raceExecutor.submit(() -> {
					ready.countDown();
					assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
					return this.mockMvc
						.perform(postConfirm(this.groupAId, raceMeeting.getId(), this.memberAn,
								"{\"confirmedSlotId\":%d,\"externalLink\":\"https://meet.google.com/race-1\"}"
									.formatted(slot1)))
						.andReturn();
				});
				Future<MvcResult> req2 = raceExecutor.submit(() -> {
					ready.countDown();
					assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
					return this.mockMvc
						.perform(postConfirm(this.groupAId, raceMeeting.getId(), this.leader,
								"{\"confirmedSlotId\":%d,\"externalLink\":\"https://meet.google.com/race-2\"}"
									.formatted(slot2)))
						.andReturn();
				});

				assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
				start.countDown();

				MvcResult res1 = req1.get(15, TimeUnit.SECONDS);
				MvcResult res2 = req2.get(15, TimeUnit.SECONDS);
				List<Integer> statuses = List.of(res1.getResponse().getStatus(), res2.getResponse().getStatus());
				assertThat(statuses).containsExactlyInAnyOrder(200, 409);

				MvcResult winner = (res1.getResponse().getStatus() == 200) ? res1 : res2;
				MvcResult loser = (res1.getResponse().getStatus() == 200) ? res2 : res1;
				assertThat(loser.getResponse().getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
				assertThat(loser.getResponse().getContentAsString()).contains("MEETING_ALREADY_CONFIRMED");

				Long winningSlotId = ((Number) JsonPath.read(winner.getResponse().getContentAsString(), "$.confirmedSlotId"))
					.longValue();
				String winningLink = JsonPath.read(winner.getResponse().getContentAsString(), "$.externalLink");
				Meeting savedRace = this.meetingRepository.findById(raceMeeting.getId()).orElseThrow();
				assertThat(savedRace.getStatus()).isEqualTo(MeetingStatus.CONFIRMED);
				assertThat(savedRace.getConfirmedSlotId()).isEqualTo(winningSlotId);
				assertThat(savedRace.getExternalLink()).isEqualTo(winningLink);
				assertThat(this.notifications.confirmedEvents()).hasSize(1);
				assertThat(this.notifications.confirmedEvents().getFirst().confirmedSlotId()).isEqualTo(winningSlotId);
			}
		}
		finally {
			raceExecutor.shutdownNow();
		}
	}

	@Test
	void concurrentVoteAndConfirmNeverRecordsVoteAfterConfirmation() throws Exception {
		// Phần 1: confirm giữ khóa dòng FOR UPDATE, vote chạm khóa qua pg_locks rồi chờ -> nhận 409 và không lưu phiếu
		CountDownLatch confirmHoldingLock = new CountDownLatch(1);
		CountDownLatch voteDispatched = new CountDownLatch(1);
		AtomicBoolean pausedOnce = new AtomicBoolean(false);
		doAnswer((invocation) -> {
			if (pausedOnce.compareAndSet(false, true)) {
				confirmHoldingLock.countDown();
				if (!voteDispatched.await(5, TimeUnit.SECONDS)) {
					throw new IllegalStateException("Quá thời gian chờ luồng bình chọn bắt đầu");
				}
				if (!awaitMeetingLockWaiter()) {
					throw new IllegalStateException("Quá thời gian chờ luồng bình chọn chạm khóa dòng cuộc họp");
				}
				this.testClock.setInstant(CONFIRM_TIME.plusSeconds(60));
			}
			return invocation.callRealMethod();
		}).when(this.groupAccessService).filterMemberIds(eq(this.groupAId), any());

		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<MvcResult> confirmFuture = executor.submit(() -> this.mockMvc
				.perform(postConfirm(this.groupAId, this.meetingId, this.leader,
						"{\"confirmedSlotId\":%d}".formatted(this.slotEarlierId)))
				.andReturn());

			Future<MvcResult> voteFuture = executor.submit(() -> {
				if (!confirmHoldingLock.await(5, TimeUnit.SECONDS)) {
					throw new IllegalStateException("Quá thời gian chờ luồng chốt lịch giữ khóa dòng");
				}
				voteDispatched.countDown();
				return this.mockMvc
					.perform(postVotes(this.groupAId, this.meetingId, this.memberAn,
							"{\"selectedSlotIds\":[%d,%d]}".formatted(this.slotEarlierId, this.slotLaterId)))
					.andReturn();
			});

			MvcResult confirmResult = confirmFuture.get(15, TimeUnit.SECONDS);
			MvcResult voteResult = voteFuture.get(15, TimeUnit.SECONDS);

			assertThat(confirmResult.getResponse().getStatus()).isEqualTo(200);
			assertThat(voteResult.getResponse().getStatus()).isEqualTo(409);
			assertThat(voteResult.getResponse().getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
			assertThat(voteResult.getResponse().getContentAsString()).contains("MEETING_ALREADY_CONFIRMED");
			assertThat(this.voteRepository.findBySlotIdIn(List.of(this.slotEarlierId, this.slotLaterId))).isEmpty();
		}
		finally {
			reset(this.groupAccessService);
			executor.shutdownNow();
		}

		// Phần 2: đua tự do nhiều vòng giữa confirm và vote -> không có bản ghi meeting_votes nào được ghi sau khi chốt
		ExecutorService raceExecutor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 5; round++) {
				this.testClock.setInstant(CONFIRM_TIME);
				Meeting raceMeeting = createTwoSlotVotingMeeting();
				List<MeetingTimeSlot> slots = this.slotRepository
					.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(raceMeeting.getId());
				long slot1 = slots.get(0).getId();
				long slot2 = slots.get(1).getId();

				CountDownLatch ready = new CountDownLatch(2);
				CountDownLatch start = new CountDownLatch(1);
				Future<MvcResult> confirmFuture = raceExecutor.submit(() -> {
					ready.countDown();
					assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
					return this.mockMvc
						.perform(postConfirm(this.groupAId, raceMeeting.getId(), this.leader,
								"{\"confirmedSlotId\":%d}".formatted(slot1)))
						.andReturn();
				});
				Future<MvcResult> voteFuture = raceExecutor.submit(() -> {
					ready.countDown();
					assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
					return this.mockMvc
						.perform(postVotes(this.groupAId, raceMeeting.getId(), this.memberAn,
								"{\"selectedSlotIds\":[%d,%d]}".formatted(slot1, slot2)))
						.andReturn();
				});

				assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
				start.countDown();

				MvcResult confirmResult = confirmFuture.get(15, TimeUnit.SECONDS);
				MvcResult voteResult = voteFuture.get(15, TimeUnit.SECONDS);

				assertThat(confirmResult.getResponse().getStatus()).isEqualTo(200);
				int voteStatus = voteResult.getResponse().getStatus();
				assertThat(voteStatus).isIn(200, 409);

				Meeting savedMeeting = this.meetingRepository.findById(raceMeeting.getId()).orElseThrow();
				assertThat(savedMeeting.getStatus()).isEqualTo(MeetingStatus.CONFIRMED);
				assertThat(savedMeeting.getConfirmedSlotId()).isEqualTo(slot1);
				List<MeetingVote> savedVotes = this.voteRepository.findBySlotIdIn(List.of(slot1, slot2));
				if (voteStatus == 409) {
					assertThat(voteResult.getResponse().getContentType())
						.startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
					assertThat(voteResult.getResponse().getContentAsString()).contains("MEETING_ALREADY_CONFIRMED");
					assertThat(savedVotes).isEmpty();
				}
				else {
					assertThat(savedVotes).hasSize(2)
						.allSatisfy((vote) -> assertThat(vote.getCreatedAt()).isBeforeOrEqualTo(savedMeeting.getUpdatedAt()));
				}

				// Sau khi cả hai đã xong, mọi lượt bình chọn tiếp theo đều phải bị chặn 409 và không làm đổi dữ liệu
				this.mockMvc.perform(postVotes(this.groupAId, raceMeeting.getId(), this.memberBinh,
						"{\"selectedSlotIds\":[%d]}".formatted(slot1)))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value("MEETING_ALREADY_CONFIRMED"));
				assertThat(this.voteRepository.findBySlotIdIn(List.of(slot1, slot2))).hasSize(savedVotes.size());
			}
		}
		finally {
			raceExecutor.shutdownNow();
		}
	}

	private Meeting createVotingMeeting(String initialExternalLink) {
		Meeting meeting = this.meetingRepository.saveAndFlush(new Meeting(this.groupAId, this.leader.getId(),
				"Cuộc họp phụ", null, initialExternalLink, CREATED_TIME));
		this.slotRepository.saveAndFlush(new MeetingTimeSlot(meeting.getId(),
				Instant.parse("2026-11-29T02:00:00Z"), Instant.parse("2026-11-29T03:00:00Z")));
		this.participantRepository.saveAndFlush(new MeetingParticipant(meeting.getId(), this.leader.getId()));
		return meeting;
	}

	private Meeting createTwoSlotVotingMeeting() {
		Meeting meeting = this.meetingRepository.saveAndFlush(new Meeting(this.groupAId, this.memberAn.getId(),
				"Cuộc họp tranh chấp", null, null, CREATED_TIME));
		this.slotRepository.saveAllAndFlush(List.of(
				new MeetingTimeSlot(meeting.getId(), Instant.parse("2026-11-29T02:00:00Z"),
						Instant.parse("2026-11-29T03:00:00Z")),
				new MeetingTimeSlot(meeting.getId(), Instant.parse("2026-11-29T07:00:00Z"),
						Instant.parse("2026-11-29T08:00:00Z"))));
		this.participantRepository.saveAllAndFlush(List.of(
				new MeetingParticipant(meeting.getId(), this.memberAn.getId()),
				new MeetingParticipant(meeting.getId(), this.memberBinh.getId())));
		return meeting;
	}

	private long getFirstSlotId(Long targetMeetingId) {
		return this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(targetMeetingId)
			.getFirst()
			.getId();
	}

	private boolean awaitMeetingLockWaiter() {
		long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (System.nanoTime() < deadlineNanos) {
			Boolean waitingOnMeetings = this.jdbcTemplate.queryForObject("""
					SELECT EXISTS (
						SELECT 1
						FROM pg_locks waiting
						JOIN pg_locks rel ON rel.pid = waiting.pid
						WHERE NOT waiting.granted
						  AND rel.relation = 'meetings'::regclass
					)
					""", Boolean.class);
			if (Boolean.TRUE.equals(waitingOnMeetings)) {
				return true;
			}
			try {
				TimeUnit.MILLISECONDS.sleep(10);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				return false;
			}
		}
		return false;
	}

	private MockHttpServletRequestBuilder postConfirm(long groupId, long targetMeetingId, User caller, String body) {
		return post("/api/groups/{groupId}/meetings/{meetingId}/confirm", groupId, targetMeetingId)
			.header(AUTHORIZATION, bearerTokenOf(caller))
			.contentType(MediaType.APPLICATION_JSON)
			.content(body);
	}

	private MockHttpServletRequestBuilder postVotes(long groupId, long targetMeetingId, User caller, String body) {
		return post("/api/groups/{groupId}/meetings/{meetingId}/votes", groupId, targetMeetingId)
			.header(AUTHORIZATION, bearerTokenOf(caller))
			.contentType(MediaType.APPLICATION_JSON)
			.content(body);
	}

	private String bearerTokenOf(User user) {
		return "Bearer " + this.jwtTokenService.issueAccessToken(user).getTokenValue();
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class FakePortsConfig {

		@Bean
		@Primary
		MutableClock testClock() {
			return new MutableClock(CONFIRM_TIME);
		}

		@Bean
		@Primary
		RecordingNotificationAdapter recordingNotificationAdapter() {
			return new RecordingNotificationAdapter();
		}

	}

	static final class MutableClock extends Clock {

		private final AtomicReference<Instant> currentInstant;

		MutableClock(Instant initialInstant) {
			this.currentInstant = new AtomicReference<>(initialInstant);
		}

		void setInstant(Instant instant) {
			this.currentInstant.set(instant);
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return Clock.fixed(this.currentInstant.get(), zone);
		}

		@Override
		public Instant instant() {
			return this.currentInstant.get();
		}

	}

	static class RecordingNotificationAdapter implements MeetingNotificationPort {

		private final List<MeetingConfirmedEvent> confirmed = new CopyOnWriteArrayList<>();

		private final AtomicBoolean shouldThrow = new AtomicBoolean(false);

		void reset() {
			this.confirmed.clear();
			this.shouldThrow.set(false);
		}

		void throwOnNextCalls(boolean value) {
			this.shouldThrow.set(value);
		}

		List<MeetingConfirmedEvent> confirmedEvents() {
			return List.copyOf(this.confirmed);
		}

		@Override
		public void notifyMeetingInvited(MeetingInvitedEvent event) {
		}

		@Override
		public void notifyMeetingConfirmed(MeetingConfirmedEvent event) {
			if (this.shouldThrow.get()) {
				throw new IllegalStateException("Mô phỏng lỗi dịch vụ thông báo");
			}
			this.confirmed.add(event);
		}

	}

}
