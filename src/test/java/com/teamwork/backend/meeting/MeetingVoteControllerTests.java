package com.teamwork.backend.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Bình chọn khung giờ họp ({@code POST /api/groups/{groupId}/meetings/{meetingId}/votes}, UC14, #28)
 * với PostgreSQL 17 qua Testcontainers và cấu hình Spring Security thật của ứng dụng.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MeetingVoteControllerTests {

	private static final TimeZone TEST_TIME_ZONE = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");

	private static final Instant BASE_TIME = Instant.parse("2026-11-26T07:00:00Z");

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
	private TransactionTemplate transactionTemplate;

	private User leader;

	private User memberAn;

	private User memberBinh;

	private User uninvitedMember;

	private User leaderB;

	private User outsider;

	private long groupAId;

	private long groupBId;

	private long meetingId;

	private long slotEarlierShorterId;

	private long slotEarlierLongerId;

	private long slotLaterSmallestId;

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
		deleteAllData();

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

		Meeting meeting = this.meetingRepository
			.saveAndFlush(new Meeting(this.groupAId, this.leader.getId(), "Họp sprint 2", null, null, BASE_TIME));
		this.meetingId = meeting.getId();

		// Tạo slot muộn nhất trước để kiểm chứng sắp xếp theo startTime/endTime chứ không theo id
		MeetingTimeSlot laterSlot = this.slotRepository.saveAndFlush(new MeetingTimeSlot(this.meetingId,
				Instant.parse("2026-11-28T07:00:00Z"), Instant.parse("2026-11-28T08:00:00Z")));
		MeetingTimeSlot earlierShorter = this.slotRepository.saveAndFlush(new MeetingTimeSlot(this.meetingId,
				Instant.parse("2026-11-28T02:00:00Z"), Instant.parse("2026-11-28T03:00:00Z")));
		MeetingTimeSlot earlierLonger = this.slotRepository.saveAndFlush(new MeetingTimeSlot(this.meetingId,
				Instant.parse("2026-11-28T02:00:00Z"), Instant.parse("2026-11-28T04:00:00Z")));
		this.slotLaterSmallestId = laterSlot.getId();
		this.slotEarlierShorterId = earlierShorter.getId();
		this.slotEarlierLongerId = earlierLonger.getId();

		this.participantRepository.saveAllAndFlush(List.of(
				new MeetingParticipant(this.meetingId, this.leader.getId()),
				new MeetingParticipant(this.meetingId, this.memberAn.getId()),
				new MeetingParticipant(this.meetingId, this.memberBinh.getId())));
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
	void invitedMemberCanVoteDeduplicateUpdateAndCancelWithoutAffectingOthers() throws Exception {
		// 1. Bình chọn mới với thứ tự đảo ngược, ID trùng lặp và kèm userId giả mạo -> lấy người gọi từ JWT
		String initialBody = "{\"userId\":%d,\"selectedSlotIds\":[%d,%d,%d,%d]}"
			.formatted(this.leader.getId(), this.slotLaterSmallestId, this.slotEarlierLongerId,
					this.slotEarlierShorterId, this.slotLaterSmallestId);
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberAn, initialBody))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.*", hasSize(2)))
			.andExpect(jsonPath("$.meetingId").value(this.meetingId))
			.andExpect(jsonPath("$.selectedSlotIds", contains(
					(int) this.slotEarlierShorterId,
					(int) this.slotEarlierLongerId,
					(int) this.slotLaterSmallestId)));

		List<Long> allSlotIds = List.of(this.slotEarlierShorterId, this.slotEarlierLongerId, this.slotLaterSmallestId);
		List<MeetingVote> savedVotes = this.voteRepository.findByUserIdAndSlotIdIn(this.memberAn.getId(), allSlotIds);
		assertThat(savedVotes).hasSize(3).allSatisfy((vote) -> assertThat(vote.getCreatedAt()).isNotNull());
		assertThat(this.voteRepository.findByUserIdAndSlotIdIn(this.leader.getId(), allSlotIds)).isEmpty();

		// Lưu phiếu của leader để kiểm chứng thao tác sửa/hủy của memberAn không ảnh hưởng người khác
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.leader,
				"{\"selectedSlotIds\":[%d]}".formatted(this.slotEarlierShorterId)))
			.andExpect(status().isOk());

		// 2. Sửa bình chọn giữ lại 1 khung giờ cũ và bỏ 2 khung giờ còn lại -> không lỗi UNIQUE
		String updateBody = "{\"selectedSlotIds\":[%d,%d]}"
			.formatted(this.slotLaterSmallestId, this.slotEarlierShorterId);
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberAn, updateBody))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.selectedSlotIds", contains(
					(int) this.slotEarlierShorterId,
					(int) this.slotLaterSmallestId)));

		assertThat(this.voteRepository.findByUserIdAndSlotIdIn(this.memberAn.getId(), allSlotIds))
			.extracting(MeetingVote::getSlotId)
			.containsExactlyInAnyOrder(this.slotEarlierShorterId, this.slotLaterSmallestId);
		assertThat(this.voteRepository.findByUserIdAndSlotIdIn(this.leader.getId(), allSlotIds))
			.extracting(MeetingVote::getSlotId)
			.containsExactly(this.slotEarlierShorterId);

		// 3. Gửi [] -> hủy toàn bộ bình chọn của memberAn, giữ nguyên phiếu của leader
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberAn, "{\"selectedSlotIds\":[]}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.meetingId").value(this.meetingId))
			.andExpect(jsonPath("$.selectedSlotIds", empty()));

		assertThat(this.voteRepository.findByUserIdAndSlotIdIn(this.memberAn.getId(), allSlotIds)).isEmpty();
		assertThat(this.voteRepository.findByUserIdAndSlotIdIn(this.leader.getId(), allSlotIds))
			.extracting(MeetingVote::getSlotId)
			.containsExactly(this.slotEarlierShorterId);
	}

	@Test
	void rejectsVotingWhenMeetingIsConfirmedAndPreventsOutdatedChanges() throws Exception {
		// Tạo phiếu ban đầu trước khi cuộc họp được chốt
		this.voteRepository.saveAndFlush(new MeetingVote(this.slotEarlierShorterId, this.memberAn.getId(), BASE_TIME));

		// Chốt cuộc họp trực tiếp trong CSDL (không phụ thuộc #30)
		this.jdbcTemplate.update("UPDATE meetings SET status = 'CONFIRMED', confirmed_slot_id = ? WHERE id = ?",
				this.slotEarlierShorterId, this.meetingId);

		// Thành viên được mời -> 409 MEETING_ALREADY_CONFIRMED (kể cả khi gửi slot không hợp lệ)
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberAn,
				"{\"selectedSlotIds\":[999999]}"))
			.andExpect(status().isConflict())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("MEETING_ALREADY_CONFIRMED"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// Thành viên không được mời -> ưu tiên 403 FORBIDDEN kể cả khi cuộc họp đã CONFIRMED
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.uninvitedMember,
				"{\"selectedSlotIds\":[%d]}".formatted(this.slotEarlierShorterId)))
			.andExpect(status().isForbidden())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("FORBIDDEN"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		assertThat(this.voteRepository.findByUserIdAndSlotIdIn(this.memberAn.getId(),
				List.of(this.slotEarlierShorterId, this.slotEarlierLongerId, this.slotLaterSmallestId)))
			.extracting(MeetingVote::getSlotId)
			.containsExactly(this.slotEarlierShorterId);
	}

	@Test
	void rejectsNonExistentOrOtherMeetingSlotsAndRollsBackPreviousVotes() throws Exception {
		this.voteRepository.saveAndFlush(new MeetingVote(this.slotEarlierShorterId, this.memberAn.getId(), BASE_TIME));

		// Tạo cuộc họp khác trong cùng nhóm A để kiểm chứng slot của cuộc họp khác bị từ chối
		Meeting otherMeeting = this.meetingRepository.saveAndFlush(
				new Meeting(this.groupAId, this.leader.getId(), "Họp khác", null, null, BASE_TIME));
		MeetingTimeSlot otherMeetingSlot = this.slotRepository.saveAndFlush(new MeetingTimeSlot(otherMeeting.getId(),
				Instant.parse("2026-11-29T02:00:00Z"), Instant.parse("2026-11-29T03:00:00Z")));

		// Slot không tồn tại -> 400 INVALID_SLOT_SELECTION
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberAn,
				"{\"selectedSlotIds\":[%d,999999]}".formatted(this.slotEarlierLongerId)))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("INVALID_SLOT_SELECTION"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// Slot thuộc cuộc họp khác -> 400 INVALID_SLOT_SELECTION
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberAn,
				"{\"selectedSlotIds\":[%d]}".formatted(otherMeetingSlot.getId())))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("INVALID_SLOT_SELECTION"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// Phiếu cũ vẫn còn nguyên
		assertThat(this.voteRepository.findByUserIdAndSlotIdIn(this.memberAn.getId(),
				List.of(this.slotEarlierShorterId, this.slotEarlierLongerId, this.slotLaterSmallestId)))
			.extracting(MeetingVote::getSlotId)
			.containsExactly(this.slotEarlierShorterId);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("validationErrorPayloads")
	void returns400ValidationErrorWhenSelectedSlotIdsInvalid(String scenario, String body, String expectedField)
			throws Exception {
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberAn, body))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[0].field").value(expectedField));
	}

	static Stream<Arguments> validationErrorPayloads() {
		return Stream.of(
				Arguments.arguments("thiếu selectedSlotIds", "{}", "selectedSlotIds"),
				Arguments.arguments("selectedSlotIds là null", "{\"selectedSlotIds\":null}", "selectedSlotIds"),
				Arguments.arguments("selectedSlotIds chứa phần tử null", "{\"selectedSlotIds\":[1,null]}",
						"selectedSlotIds[1]"));
	}

	@Test
	void returns400BadRequestForMalformedJsonOrNonNumericPathVariables() throws Exception {
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberAn, "{khong-phai-json"))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberAn,
				"{\"selectedSlotIds\":[\"khong-phai-so\"]}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		for (String wrongTypeBody : List.of("{\"selectedSlotIds\":[\"101\"]}", "{\"selectedSlotIds\":[101.5]}",
				"{\"selectedSlotIds\":101}")) {
			this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberAn, wrongTypeBody))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
				.andExpect(jsonPath("$.errors").doesNotExist());
		}

		this.mockMvc.perform(post("/api/groups/abc/meetings/{meetingId}/votes", this.meetingId)
				.header(AUTHORIZATION, bearerTokenOf(this.memberAn))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"selectedSlotIds\":[]}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		this.mockMvc.perform(post("/api/groups/{groupId}/meetings/abc/votes", this.groupAId)
				.header(AUTHORIZATION, bearerTokenOf(this.memberAn))
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"selectedSlotIds\":[]}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void enforcesAuthorizationAndBlocksUninvitedOutsidersAndCrossGroupAccess() throws Exception {
		String validBody = "{\"selectedSlotIds\":[%d]}".formatted(this.slotEarlierShorterId);

		// Chưa đăng nhập -> 401 UNAUTHORIZED (ưu tiên trước cả tham số đường dẫn sai)
		this.mockMvc.perform(post("/api/groups/abc/meetings/xyz/votes")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{khong-phai-json"))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		// Token sai chữ ký/định dạng -> 401 UNAUTHORIZED
		this.mockMvc.perform(post("/api/groups/{groupId}/meetings/{meetingId}/votes", this.groupAId, this.meetingId)
				.header(AUTHORIZATION, "Bearer token-khong-hop-le")
				.contentType(MediaType.APPLICATION_JSON)
				.content(validBody))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		// Token đã hết hạn -> 401 UNAUTHORIZED
		Instant now = Instant.now();
		JwtClaimsSet expiredClaims = JwtClaimsSet.builder()
			.subject(this.memberAn.getId().toString())
			.issuedAt(now.minus(Duration.ofDays(2)))
			.expiresAt(now.minus(Duration.ofDays(1)))
			.build();
		String expiredToken = this.jwtEncoder
			.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), expiredClaims))
			.getTokenValue();
		this.mockMvc.perform(post("/api/groups/{groupId}/meetings/{meetingId}/votes", this.groupAId, this.meetingId)
				.header(AUTHORIZATION, "Bearer " + expiredToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content(validBody))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		// Thành viên nhóm nhưng không nằm trong meeting_participants -> 403 FORBIDDEN
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.uninvitedMember, validBody))
			.andExpect(status().isForbidden())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		// Người ngoài nhóm gửi payload sai @Valid -> ưu tiên 400 VALIDATION_ERROR trước 404
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.outsider, "{\"selectedSlotIds\":null}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

		// Người ngoài nhóm -> 404 NOT_FOUND
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.outsider, validBody))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		// Thành viên nhóm B gọi vào nhóm A -> 404 NOT_FOUND
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.leaderB, validBody))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		// Thành viên nhóm A gọi meeting thuộc nhóm B -> 404 NOT_FOUND
		Meeting meetingB = this.meetingRepository.saveAndFlush(
				new Meeting(this.groupBId, this.leaderB.getId(), "Họp nhóm B", null, null, BASE_TIME));
		MeetingTimeSlot slotB = this.slotRepository.saveAndFlush(new MeetingTimeSlot(meetingB.getId(),
				Instant.parse("2026-11-28T02:00:00Z"), Instant.parse("2026-11-28T03:00:00Z")));
		this.participantRepository.saveAndFlush(new MeetingParticipant(meetingB.getId(), this.leaderB.getId()));
		this.mockMvc.perform(postVotes(this.groupAId, meetingB.getId(), this.leader,
				"{\"selectedSlotIds\":[%d]}".formatted(slotB.getId())))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		// meetingId không tồn tại -> 404 NOT_FOUND
		this.mockMvc.perform(postVotes(this.groupAId, meetingB.getId() + 9999L, this.memberAn, validBody))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		// Thành viên từng được mời nhưng bị xóa khỏi group_members -> 404 NOT_FOUND
		this.jdbcTemplate.update("DELETE FROM group_members WHERE group_id = ? AND user_id = ?",
				this.groupAId, this.memberBinh.getId());
		this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberBinh, validBody))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void concurrentVotesBySameUserSerializeCleanlyWithoutUniqueConstraintErrors() throws Exception {
		String payloadOne = "{\"selectedSlotIds\":[%d,%d]}"
			.formatted(this.slotEarlierShorterId, this.slotEarlierLongerId);
		String payloadTwo = "{\"selectedSlotIds\":[%d,%d]}"
			.formatted(this.slotEarlierLongerId, this.slotLaterSmallestId);
		Set<Long> expectedChoiceOne = Set.of(this.slotEarlierShorterId, this.slotEarlierLongerId);
		Set<Long> expectedChoiceTwo = Set.of(this.slotEarlierLongerId, this.slotLaterSmallestId);
		List<Long> allSlotIds = List.of(this.slotEarlierShorterId, this.slotEarlierLongerId, this.slotLaterSmallestId);

		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 5; round++) {
				CountDownLatch ready = new CountDownLatch(2);
				CountDownLatch start = new CountDownLatch(1);

				Future<Integer> first = executor.submit(() -> performConcurrentVote(ready, start, payloadOne));
				Future<Integer> second = executor.submit(() -> performConcurrentVote(ready, start, payloadTwo));

				assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
				start.countDown();

				assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(200);
				assertThat(second.get(15, TimeUnit.SECONDS)).isEqualTo(200);

				List<Long> persistedSlotIds = this.voteRepository
					.findByUserIdAndSlotIdIn(this.memberAn.getId(), allSlotIds)
					.stream()
					.map(MeetingVote::getSlotId)
					.toList();
				assertThat(persistedSlotIds).hasSize(2);
				assertThat(Set.copyOf(persistedSlotIds)).isIn(expectedChoiceOne, expectedChoiceTwo);
			}
		}
		finally {
			executor.shutdownNow();
		}
	}

	@Test
	void concurrentVoteWaitingOnConfirmedRowLockReceives409AndSavesNothing() throws Exception {
		String validBody = "{\"selectedSlotIds\":[%d]}".formatted(this.slotEarlierShorterId);
		CountDownLatch lockAcquired = new CountDownLatch(1);
		CountDownLatch voteStarted = new CountDownLatch(1);

		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<Void> confirmTransaction = executor.submit(() -> {
				this.transactionTemplate.executeWithoutResult((txStatus) -> {
					this.jdbcTemplate.queryForObject("SELECT id FROM meetings WHERE id = ? FOR UPDATE", Long.class,
							this.meetingId);
					lockAcquired.countDown();
					try {
						if (!voteStarted.await(5, TimeUnit.SECONDS)) {
							throw new IllegalStateException("Quá thời gian chờ luồng bình chọn bắt đầu");
						}
					}
					catch (InterruptedException ex) {
						Thread.currentThread().interrupt();
						throw new IllegalStateException(ex);
					}
					if (!awaitMeetingLockWaiter()) {
						throw new IllegalStateException("Quá thời gian chờ luồng bình chọn chạm khóa dòng cuộc họp");
					}
					this.jdbcTemplate.update(
							"UPDATE meetings SET status = 'CONFIRMED', confirmed_slot_id = ? WHERE id = ?",
							this.slotEarlierShorterId, this.meetingId);
				});
				return null;
			});

			Future<MvcResult> voteResponse = executor.submit(() -> {
				if (!lockAcquired.await(5, TimeUnit.SECONDS)) {
					throw new IllegalStateException("Quá thời gian chờ giữ khóa dòng cuộc họp");
				}
				voteStarted.countDown();
				return this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberAn, validBody))
					.andReturn();
			});

			confirmTransaction.get(15, TimeUnit.SECONDS);
			MvcResult result = voteResponse.get(15, TimeUnit.SECONDS);

			assertThat(result.getResponse().getStatus()).isEqualTo(409);
			assertThat(result.getResponse().getContentAsString()).contains("MEETING_ALREADY_CONFIRMED");
			assertThat(this.voteRepository.findByUserIdAndSlotIdIn(this.memberAn.getId(),
					List.of(this.slotEarlierShorterId, this.slotEarlierLongerId, this.slotLaterSmallestId)))
				.isEmpty();
		}
		finally {
			executor.shutdownNow();
		}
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

	private int performConcurrentVote(CountDownLatch ready, CountDownLatch start, String body) throws Exception {
		ready.countDown();
		if (!start.await(5, TimeUnit.SECONDS)) {
			throw new IllegalStateException("Quá thời gian chờ đồng bộ luồng bình chọn");
		}
		ResultActions result = this.mockMvc.perform(postVotes(this.groupAId, this.meetingId, this.memberAn, body));
		return result.andReturn().getResponse().getStatus();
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

}
