package com.teamwork.backend.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.anyList;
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
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Tạo cuộc họp và đề xuất khung giờ ({@code POST /api/groups/{groupId}/meetings}, UC13, #27) với
 * PostgreSQL 17 qua Testcontainers và cấu hình Spring Security thật của ứng dụng.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, MeetingControllerTests.FakePortsConfig.class })
class MeetingControllerTests {

	private static final Instant FIXED_NOW = Instant.parse("2026-11-26T07:00:00Z");

	private static final TimeZone TEST_TIME_ZONE = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");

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

	@MockitoSpyBean
	private MeetingParticipantRepository participantRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private RecordingNotificationAdapter notifications;

	private User leader;

	private User memberAn;

	private User memberBinh;

	private User leaderB;

	private User outsider;

	private long groupAId;

	private long groupBId;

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
		reset(this.participantRepository);
		deleteAllData();
		this.notifications.reset();

		this.leader = this.userRepository.saveAndFlush(new User("Nguyễn Minh Tuấn", "tuan@example.com", "$2a$10$hash"));
		this.memberAn = this.userRepository.saveAndFlush(new User("Lê Hoàng An", "an@example.com", "$2a$10$hash"));
		this.memberBinh = this.userRepository.saveAndFlush(new User("Trần Thái Bình", "binh@example.com", "$2a$10$hash"));
		this.leaderB = this.userRepository.saveAndFlush(new User("Phạm Văn Dũng", "dung@example.com", "$2a$10$hash"));
		this.outsider = this.userRepository.saveAndFlush(new User("Người Ngoài Nhóm", "ngoai@example.com", "$2a$10$hash"));

		WorkGroup groupA = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm A", "Nhóm chính"));
		WorkGroup groupB = this.workGroupRepository.saveAndFlush(new WorkGroup("Nhóm B", "Nhóm khác"));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.leader, GroupRole.LEADER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.memberAn, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupA, this.memberBinh, GroupRole.MEMBER));
		this.groupMemberRepository.saveAndFlush(new GroupMember(groupB, this.leaderB, GroupRole.LEADER));
		this.groupAId = groupA.getId();
		this.groupBId = groupB.getId();
	}

	@AfterEach
	void cleanUp() {
		reset(this.participantRepository);
		deleteAllData();
	}

	private void deleteAllData() {
		this.meetingRepository.deleteAllInBatch();
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	@Test
	void leaderCanCreateMeetingAndPersistsUtcAndPublishesNotificationAfterCommit() throws Exception {
		String body = """
				{
				  "title": "  Họp kiểm tra tiến độ sprint 2  ",
				  "description": "  Rà soát API  ",
				  "externalLink": "  https://meet.google.com/cnpm-progress-sync  ",
				  "invitedUserIds": [%d, %d, %d],
				  "timeSlots": [
				    { "startTime": "2026-11-28T14:00:00+07:00", "endTime": "2026-11-28T15:00:00+07:00" },
				    { "startTime": "2026-11-28T09:00:00+07:00", "endTime": "2026-11-28T10:00:00+07:00" }
				  ]
				}
				""".formatted(this.memberBinh.getId(), this.memberAn.getId(), this.memberBinh.getId());

		String responseBody = this.mockMvc.perform(postMeetings(this.groupAId, this.leader, body))
			.andExpect(status().isCreated())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.*", hasSize(16)))
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.groupId").value(this.groupAId))
			.andExpect(jsonPath("$.title").value("Họp kiểm tra tiến độ sprint 2"))
			.andExpect(jsonPath("$.description").value("Rà soát API"))
			.andExpect(jsonPath("$.externalLink").value("https://meet.google.com/cnpm-progress-sync"))
			.andExpect(jsonPath("$.status").value("VOTING"))
			.andExpect(jsonPath("$.confirmedSlotId").isEmpty())
			.andExpect(jsonPath("$.confirmedStartTime").isEmpty())
			.andExpect(jsonPath("$.confirmedEndTime").isEmpty())
			.andExpect(jsonPath("$.creator.id").value(this.leader.getId()))
			.andExpect(jsonPath("$.creator.fullName").value("Nguyễn Minh Tuấn"))
			.andExpect(jsonPath("$.isInvited").value(true))
			.andExpect(jsonPath("$.totalInvited").value(3))
			.andExpect(jsonPath("$.participants", hasSize(3)))
			.andExpect(jsonPath("$.participants[0].id").value(this.memberAn.getId()))
			.andExpect(jsonPath("$.participants[1].id").value(this.leader.getId()))
			.andExpect(jsonPath("$.participants[2].id").value(this.memberBinh.getId()))
			.andExpect(jsonPath("$.timeSlots", hasSize(2)))
			.andExpect(jsonPath("$.timeSlots[0].startTime").value("2026-11-28T02:00:00Z"))
			.andExpect(jsonPath("$.timeSlots[0].endTime").value("2026-11-28T03:00:00Z"))
			.andExpect(jsonPath("$.timeSlots[1].startTime").value("2026-11-28T07:00:00Z"))
			.andExpect(jsonPath("$.timeSlots[1].endTime").value("2026-11-28T08:00:00Z"))
			.andExpect(jsonPath("$.createdAt", matchesPattern(ISO_UTC_SECONDS)))
			.andExpect(jsonPath("$.updatedAt", matchesPattern(ISO_UTC_SECONDS)))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		Long slotId = ((Number) JsonPath.read(responseBody, "$.timeSlots[0].id")).longValue();
		String storedStart = this.jdbcTemplate.queryForObject(
				"SELECT to_char(start_time AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"') FROM meeting_time_slots WHERE id = ?",
				String.class, slotId);
		assertThat(storedStart).isEqualTo("2026-11-28T02:00:00Z");

		assertThat(this.notifications.invitedEvents()).hasSize(1);
		assertThat(this.notifications.invitedEvents().getFirst().creatorFullName()).isEqualTo("Nguyễn Minh Tuấn");
		assertThat(this.notifications.invitedEvents().getFirst().recipientUserIds())
			.containsExactlyInAnyOrder(this.memberAn.getId(), this.memberBinh.getId());
	}

	@Test
	void memberCanCreateMeetingWithCreatorIncludedOrOmittedOrEmptyInviteesAndOverlappingSlots() throws Exception {
		// MEMBER tạo, có sẵn creator trong invitedUserIds và hai khung giờ giao nhau một phần
		String memberBody = """
				{
				  "title": "Họp kỹ thuật",
				  "description": "   ",
				  "externalLink": "   ",
				  "invitedUserIds": [%d, %d],
				  "timeSlots": [
				    { "startTime": "2026-11-28T09:00:00+07:00", "endTime": "2026-11-28T11:00:00+07:00" },
				    { "startTime": "2026-11-28T10:00:00+07:00", "endTime": "2026-11-28T12:00:00+07:00" }
				  ]
				}
				""".formatted(this.memberAn.getId(), this.memberBinh.getId());

		this.mockMvc.perform(postMeetings(this.groupAId, this.memberAn, memberBody))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.creator.id").value(this.memberAn.getId()))
			.andExpect(jsonPath("$.description").isEmpty())
			.andExpect(jsonPath("$.externalLink").isEmpty())
			.andExpect(jsonPath("$.totalInvited").value(2))
			.andExpect(jsonPath("$.isInvited").value(true));

		// invitedUserIds = [] -> chỉ còn creator, không gửi thông báo mời họp
		this.notifications.reset();
		String emptyInviteesBody = """
				{
				  "title": "Họp nhanh",
				  "invitedUserIds": [],
				  "timeSlots": [
				    { "startTime": "2026-11-29T02:00:00Z", "endTime": "2026-11-29T03:00:00Z" }
				  ]
				}
				""";
		this.mockMvc.perform(postMeetings(this.groupAId, this.memberBinh, emptyInviteesBody))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.totalInvited").value(1))
			.andExpect(jsonPath("$.participants", hasSize(1)))
			.andExpect(jsonPath("$.participants[0].id").value(this.memberBinh.getId()));
		assertThat(this.notifications.invitedEvents()).isEmpty();

		// Không truyền invitedUserIds (null) -> vẫn chỉ còn creator
		String nullInviteesBody = """
				{
				  "title": "Họp không truyền invitedUserIds",
				  "timeSlots": [
				    { "startTime": "2026-11-29T04:00:00Z", "endTime": "2026-11-29T05:00:00Z" }
				  ]
				}
				""";
		this.mockMvc.perform(postMeetings(this.groupAId, this.memberBinh, nullInviteesBody))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.totalInvited").value(1));
	}

	@Test
	void fieldsAndTimeSlotsAtExactMaxBoundariesAreAccepted() throws Exception {
		String maxTitle = "t".repeat(200);
		String maxDescription = "d".repeat(2000);
		String maxExternalLink = "https://meet.google.com/" + "a".repeat(476);
		String twentySlots = IntStream.range(0, 20)
			.mapToObj((i) -> "{\"startTime\":\"2026-11-28T%02d:00:00Z\",\"endTime\":\"2026-11-28T%02d:30:00Z\"}"
				.formatted(i, i))
			.collect(Collectors.joining(","));

		String body = """
				{
				  "title": "  %s  ",
				  "description": "%s",
				  "externalLink": "%s",
				  "timeSlots": [%s]
				}
				""".formatted(maxTitle, maxDescription, maxExternalLink, twentySlots);

		this.mockMvc.perform(postMeetings(this.groupAId, this.leader, body))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.title").value(maxTitle))
			.andExpect(jsonPath("$.description").value(maxDescription))
			.andExpect(jsonPath("$.externalLink").value(maxExternalLink))
			.andExpect(jsonPath("$.timeSlots", hasSize(20)));
	}

	@Test
	void notificationFailureDoesNotBreakMeetingCreation() throws Exception {
		this.notifications.throwOnNextCalls(true);
		String body = """
				{
				  "title": "Họp bất chấp lỗi thông báo",
				  "invitedUserIds": [%d],
				  "timeSlots": [
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" }
				  ]
				}
				""".formatted(this.memberAn.getId());

		this.mockMvc.perform(postMeetings(this.groupAId, this.leader, body))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.title").value("Họp bất chấp lỗi thông báo"));
		assertThat(this.meetingRepository.count()).isEqualTo(1);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidFieldPayloads")
	void invalidFieldsReturn400ValidationErrorAndSaveNothing(String scenario, String body, String expectedField)
			throws Exception {
		this.mockMvc.perform(postMeetings(this.groupAId, this.leader, body))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[0].field").value(expectedField));

		assertNoMeetingPersisted();
	}

	static Stream<Arguments> invalidFieldPayloads() {
		String validSlot = "{\"startTime\":\"2026-11-28T02:00:00Z\",\"endTime\":\"2026-11-28T03:00:00Z\"}";
		String twentyOneSlots = IntStream.range(0, 21)
			.mapToObj((i) -> "{\"startTime\":\"2026-11-28T%02d:00:00Z\",\"endTime\":\"2026-11-28T%02d:30:00Z\"}"
				.formatted(i, i))
			.collect(Collectors.joining(","));

		return Stream.of(
				arguments("tiêu đề trống", "{\"title\":\"   \",\"timeSlots\":[" + validSlot + "]}", "title"),
				arguments("tiêu đề quá 200 ký tự",
						"{\"title\":\"" + "a".repeat(201) + "\",\"timeSlots\":[" + validSlot + "]}", "title"),
				arguments("mô tả quá 2000 ký tự",
						"{\"title\":\"Họp\",\"description\":\"" + "a".repeat(2001) + "\",\"timeSlots\":[" + validSlot
								+ "]}",
						"description"),
				arguments("externalLink sai định dạng",
						"{\"title\":\"Họp\",\"externalLink\":\"ftp://meet.google.com/abc\",\"timeSlots\":["
								+ validSlot + "]}",
						"externalLink"),
				arguments("externalLink quá 500 ký tự",
						"{\"title\":\"Họp\",\"externalLink\":\"https://example.com/" + "a".repeat(490)
								+ "\",\"timeSlots\":[" + validSlot + "]}",
						"externalLink"),
				arguments("invitedUserIds chứa null",
						"{\"title\":\"Họp\",\"invitedUserIds\":[2,null],\"timeSlots\":[" + validSlot + "]}",
						"invitedUserIds[1]"),
				arguments("timeSlots rỗng", "{\"title\":\"Họp\",\"timeSlots\":[]}", "timeSlots"),
				arguments("timeSlots là null", "{\"title\":\"Họp\",\"timeSlots\":null}", "timeSlots"),
				arguments("timeSlots quá 20 khung", "{\"title\":\"Họp\",\"timeSlots\":[" + twentyOneSlots + "]}",
						"timeSlots"),
				arguments("timeSlots chứa null", "{\"title\":\"Họp\",\"timeSlots\":[null]}", "timeSlots[0]"),
				arguments("thiếu startTime",
						"{\"title\":\"Họp\",\"timeSlots\":[{\"endTime\":\"2026-11-28T03:00:00Z\"}]}",
						"timeSlots[0].startTime"),
				arguments("thiếu endTime",
						"{\"title\":\"Họp\",\"timeSlots\":[{\"startTime\":\"2026-11-28T02:00:00Z\"}]}",
						"timeSlots[0].endTime"));
	}

	@Test
	void malformedJsonMissingTimezoneOffsetAndNonNumericGroupIdReturn400BadRequest() throws Exception {
		this.mockMvc.perform(postMeetings(this.groupAId, this.leader, "{khong-phai-json"))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		String missingOffsetBody = """
				{
				  "title": "Họp thiếu offset",
				  "timeSlots": [
				    { "startTime": "2026-11-28T09:00:00", "endTime": "2026-11-28T10:00:00" }
				  ]
				}
				""";
		this.mockMvc.perform(postMeetings(this.groupAId, this.leader, missingOffsetBody))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		String numericTimestampBody = """
				{
				  "title": "Họp timestamp dạng số",
				  "timeSlots": [
				    { "startTime": 1890000000, "endTime": 1890003600 }
				  ]
				}
				""";
		this.mockMvc.perform(postMeetings(this.groupAId, this.leader, numericTimestampBody))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		String validBody = """
				{
				  "title": "Họp",
				  "timeSlots": [
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" }
				  ]
				}
				""";
		this.mockMvc.perform(post("/api/groups/abc/meetings")
				.header(AUTHORIZATION, bearerTokenOf(this.leader))
				.contentType(MediaType.APPLICATION_JSON)
				.content(validBody))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void rejectsInvalidTimeSlotsAndNonMemberParticipantsAndRollsBackTransaction() throws Exception {
		// Khung giờ ở quá khứ / đúng bằng FIXED_NOW (2026-11-26T07:00:00Z)
		String pastBody = """
				{
				  "title": "Họp quá khứ",
				  "timeSlots": [
				    { "startTime": "2026-11-26T07:00:00Z", "endTime": "2026-11-26T08:00:00Z" }
				  ]
				}
				""";
		this.mockMvc.perform(postMeetings(this.groupAId, this.leader, pastBody))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_TIME_SLOT"));

		// startTime >= endTime
		String reversedBody = """
				{
				  "title": "Họp ngược giờ",
				  "timeSlots": [
				    { "startTime": "2026-11-28T05:00:00Z", "endTime": "2026-11-28T05:00:00Z" }
				  ]
				}
				""";
		this.mockMvc.perform(postMeetings(this.groupAId, this.leader, reversedBody))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_TIME_SLOT"));

		// Trùng hoàn toàn sau khi quy đổi múi giờ (+07:00 và Z)
		String duplicateBody = """
				{
				  "title": "Họp trùng khung giờ",
				  "timeSlots": [
				    { "startTime": "2026-11-28T09:00:00+07:00", "endTime": "2026-11-28T10:00:00+07:00" },
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" }
				  ]
				}
				""";
		this.mockMvc.perform(postMeetings(this.groupAId, this.leader, duplicateBody))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_TIME_SLOT"));

		// Mời người ngoài nhóm
		String inviteOutsiderBody = """
				{
				  "title": "Họp mời người ngoài",
				  "invitedUserIds": [%d, %d],
				  "timeSlots": [
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" }
				  ]
				}
				""".formatted(this.memberAn.getId(), this.outsider.getId());
		this.mockMvc.perform(postMeetings(this.groupAId, this.leader, inviteOutsiderBody))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_PARTICIPANT"));

		// Mời thành viên thuộc nhóm B vào cuộc họp nhóm A -> 400 INVALID_PARTICIPANT
		String inviteOtherGroupMemberBody = """
				{
				  "title": "Họp mời thành viên nhóm khác",
				  "invitedUserIds": [%d],
				  "timeSlots": [
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" }
				  ]
				}
				""".formatted(this.leaderB.getId());
		this.mockMvc.perform(postMeetings(this.groupAId, this.leader, inviteOtherGroupMemberBody))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_PARTICIPANT"));
		assertNoMeetingPersisted();

		// Lỗi xảy ra giữa chừng sau khi đã lưu meetings và meeting_time_slots -> rollback toàn bộ 3 bảng
		doThrow(new IllegalStateException("Lỗi giả lập khi lưu người tham gia")).when(this.participantRepository)
			.saveAll(anyList());
		try {
			String validBody = """
					{
					  "title": "Họp kiểm tra rollback",
					  "invitedUserIds": [%d],
					  "timeSlots": [
					    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" }
					  ]
					}
					""".formatted(this.memberAn.getId());
			this.mockMvc.perform(postMeetings(this.groupAId, this.leader, validBody))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
		}
		finally {
			reset(this.participantRepository);
		}
		assertNoMeetingPersisted();
		assertThat(this.notifications.invitedEvents()).isEmpty();
	}

	@Test
	void blocksNonGroupMemberWith404AndUnauthenticatedOrExpiredTokenWith401() throws Exception {
		String validBody = """
				{
				  "title": "Họp bảo mật",
				  "timeSlots": [
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" }
				  ]
				}
				""";

		// Không có token -> 401
		this.mockMvc.perform(post("/api/groups/{groupId}/meetings", this.groupAId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(validBody))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		// Token sai định dạng/chữ ký -> 401
		this.mockMvc.perform(post("/api/groups/{groupId}/meetings", this.groupAId)
				.header(AUTHORIZATION, "Bearer token-khong-hop-le")
				.contentType(MediaType.APPLICATION_JSON)
				.content(validBody))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		// Token hết hạn -> 401
		Instant now = Instant.now();
		JwtClaimsSet expiredClaims = JwtClaimsSet.builder()
			.subject(this.leader.getId().toString())
			.issuedAt(now.minus(Duration.ofDays(2)))
			.expiresAt(now.minus(Duration.ofDays(1)))
			.build();
		String expiredToken = this.jwtEncoder
			.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), expiredClaims))
			.getTokenValue();
		this.mockMvc.perform(post("/api/groups/{groupId}/meetings", this.groupAId)
				.header(AUTHORIZATION, "Bearer " + expiredToken)
				.contentType(MediaType.APPLICATION_JSON)
				.content(validBody))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		// Đã đăng nhập nhưng không thuộc nhóm -> 404 NOT_FOUND và không lộ tên nhóm
		String outsiderResponse = this.mockMvc.perform(postMeetings(this.groupAId, this.outsider, validBody))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(outsiderResponse).doesNotContain("Nhóm A");

		// Thành viên nhóm B gọi vào nhóm A (và ngược lại) -> 404 NOT_FOUND
		this.mockMvc.perform(postMeetings(this.groupAId, this.leaderB, validBody))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		this.mockMvc.perform(postMeetings(this.groupBId, this.leader, validBody))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		// Nhóm không tồn tại -> 404 NOT_FOUND
		this.mockMvc.perform(postMeetings(this.groupBId + 1000L, this.leader, validBody))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		assertNoMeetingPersisted();
	}

	@Test
	void enforcesErrorCheckOrderWhenMultipleErrorsCoexist() throws Exception {
		// 1. Chưa đăng nhập + groupId không phải số + JSON hỏng -> ưu tiên 401 UNAUTHORIZED
		this.mockMvc.perform(post("/api/groups/abc/meetings")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{khong-phai-json"))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		// 2. Người ngoài nhóm gửi body vi phạm @Valid -> ưu tiên 400 VALIDATION_ERROR trước 404
		String invalidValidationBody = """
				{
				  "title": "   ",
				  "timeSlots": [
				    { "startTime": "2026-11-28T02:00:00Z", "endTime": "2026-11-28T03:00:00Z" }
				  ]
				}
				""";
		this.mockMvc.perform(postMeetings(this.groupAId, this.outsider, invalidValidationBody))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[0].field").value("title"));

		// 3. Người ngoài nhóm gửi khung giờ quá khứ -> ưu tiên 404 NOT_FOUND trước 400 INVALID_TIME_SLOT
		String pastSlotBody = """
				{
				  "title": "Họp",
				  "timeSlots": [
				    { "startTime": "2026-11-26T06:00:00Z", "endTime": "2026-11-26T07:00:00Z" }
				  ]
				}
				""";
		this.mockMvc.perform(postMeetings(this.groupAId, this.outsider, pastSlotBody))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		// 4. Thành viên nhóm gửi đồng thời khung giờ quá khứ và mời người ngoài nhóm -> 400 INVALID_TIME_SLOT
		// trước 400 INVALID_PARTICIPANT
		String pastSlotAndOutsiderBody = """
				{
				  "title": "Họp",
				  "invitedUserIds": [%d],
				  "timeSlots": [
				    { "startTime": "2026-11-26T06:00:00Z", "endTime": "2026-11-26T07:00:00Z" }
				  ]
				}
				""".formatted(this.outsider.getId());
		this.mockMvc.perform(postMeetings(this.groupAId, this.leader, pastSlotAndOutsiderBody))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("INVALID_TIME_SLOT"));

		assertNoMeetingPersisted();
	}

	private void assertNoMeetingPersisted() {
		assertThat(this.meetingRepository.count()).isZero();
		assertThat(this.slotRepository.count()).isZero();
		assertThat(this.participantRepository.count()).isZero();
	}

	private MockHttpServletRequestBuilder postMeetings(long groupId, User caller, String body) {
		return post("/api/groups/{groupId}/meetings", groupId)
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
		Clock testClock() {
			return Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
		}

		@Bean
		@Primary
		RecordingNotificationAdapter recordingNotificationAdapter() {
			return new RecordingNotificationAdapter();
		}

	}

	static class RecordingNotificationAdapter implements MeetingNotificationPort {

		private final List<MeetingInvitedEvent> invited = new ArrayList<>();

		private final AtomicBoolean shouldThrow = new AtomicBoolean(false);

		void reset() {
			this.invited.clear();
			this.shouldThrow.set(false);
		}

		void throwOnNextCalls(boolean value) {
			this.shouldThrow.set(value);
		}

		List<MeetingInvitedEvent> invitedEvents() {
			return List.copyOf(this.invited);
		}

		@Override
		public void notifyMeetingInvited(MeetingInvitedEvent event) {
			if (this.shouldThrow.get()) {
				throw new IllegalStateException("Mô phỏng lỗi dịch vụ thông báo");
			}
			this.invited.add(event);
		}

		@Override
		public void notifyMeetingConfirmed(MeetingConfirmedEvent event) {
		}

	}

}
