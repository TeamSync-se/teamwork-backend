package com.teamwork.backend.group;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Mời thành viên, xem, chấp nhận và từ chối lời mời (issue #13, UC04, UC05) với cơ sở dữ liệu thật và cấu hình Spring
 * Security thật của ứng dụng.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InvitationControllerTests {

	private static final String INVITATIONS_PATH = "/api/invitations";

	private static final String ISO_UTC_SECONDS = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z";

	/** Thời hạn mặc định của lời mời ({@code INVITATION_TTL}, #35). */
	private static final Duration TTL = Duration.ofDays(7);

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private InvitationRepository invitationRepository;

	@Autowired
	private JwtTokenService jwtTokenService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	/** Trưởng nhóm của {@link #group}. */
	private User leader;

	/** Thành viên thường của {@link #group}. */
	private User member;

	/** Đã có tài khoản, chưa thuộc nhóm nào: người được mời trong các test. */
	private User invitee;

	/** Không thuộc nhóm nào và không được mời. */
	private User outsider;

	/** Trưởng nhóm của {@link #otherGroup}. */
	private User otherLeader;

	private WorkGroup group;

	private WorkGroup otherGroup;

	@BeforeEach
	void createGroups() {
		deleteAllData();
		this.leader = this.userRepository.save(new User("Trần Hoàng Nam", "leader@example.com", "$2a$10$hash"));
		this.member = this.userRepository.save(new User("Lê Thị Hoa", "member@example.com", "$2a$10$hash"));
		this.invitee = this.userRepository.save(new User("Nguyễn Minh Tuấn", "invitee@example.com", "$2a$10$hash"));
		this.outsider = this.userRepository.save(new User("Phạm Văn Đức", "outsider@example.com", "$2a$10$hash"));
		this.otherLeader = this.userRepository.save(new User("Võ Thị Lan", "other-leader@example.com", "$2a$10$hash"));

		this.group = this.workGroupRepository
			.save(new WorkGroup("Đồ án Công nghệ phần mềm", "Không gian làm việc môn học SE104"));
		this.otherGroup = this.workGroupRepository.save(new WorkGroup("Nhóm khác", null));
		this.groupMemberRepository.save(new GroupMember(this.group, this.leader, GroupRole.LEADER));
		this.groupMemberRepository.save(new GroupMember(this.group, this.member, GroupRole.MEMBER));
		this.groupMemberRepository.save(new GroupMember(this.otherGroup, this.otherLeader, GroupRole.LEADER));
	}

	/** Các lớp test khác dùng chung CSDL và xóa bảng {@code users}; lời mời và thành viên còn lại sẽ chặn việc đó. */
	@AfterEach
	void deleteAllData() {
		this.invitationRepository.deleteAllInBatch();
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	// ---------------------------------------------------------------- POST /api/groups/{groupId}/invitations

	@Test
	void inviteRegisteredUserReturns201AndSavesPendingInvitation() throws Exception {
		String body = this.mockMvc.perform(invite(this.leader, this.group.getId(), emailJson("invitee@example.com")))
			.andExpect(status().isCreated())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			// Đúng 6 trường của hợp đồng, không có họ tên người được mời
			.andExpect(jsonPath("$.*", hasSize(6)))
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.groupId").value(this.group.getId()))
			.andExpect(jsonPath("$.inviteeEmail").value("invitee@example.com"))
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.sentAt", matchesPattern(ISO_UTC_SECONDS)))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		long invitationId = ((Number) JsonPath.read(body, "$.id")).longValue();
		Map<String, Object> saved = this.jdbcTemplate.queryForMap(
				"SELECT group_id, inviter_id, invitee_email, role, status, created_at FROM invitations WHERE id = ?",
				invitationId);
		assertThat(saved).containsEntry("group_id", this.group.getId())
			.containsEntry("inviter_id", this.leader.getId())
			.containsEntry("invitee_email", "invitee@example.com")
			.containsEntry("role", "MEMBER")
			.containsEntry("status", "PENDING");
		// Thời điểm trả về giống hệt thời điểm đọc lại từ CSDL
		assertThat(((Timestamp) saved.get("created_at")).toInstant())
			.isEqualTo(Instant.parse(JsonPath.read(body, "$.sentAt")));
		// Hạn xác nhận = thời điểm gửi + INVITATION_TTL (mặc định 7 ngày, #35)
		assertThat(Instant.parse(JsonPath.<String>read(body, "$.expiresAt")))
			.isEqualTo(Instant.parse(JsonPath.<String>read(body, "$.sentAt")).plus(TTL));
		// Người được mời chưa vào nhóm cho đến khi chấp nhận
		assertThat(this.groupMemberRepository.findRole(this.group.getId(), this.invitee.getId())).isEmpty();
	}

	/** Như đăng nhập (#8): bỏ khoảng trắng hai đầu, không phân biệt chữ hoa, chữ thường; lưu ở dạng chữ thường. */
	@Test
	void inviteFindsAccountIgnoringCaseAndSurroundingSpaces() throws Exception {
		this.mockMvc.perform(invite(this.leader, this.group.getId(), emailJson("  Invitee@EXAMPLE.com  ")))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.inviteeEmail").value("invitee@example.com"));

		assertThat(this.jdbcTemplate.queryForObject("SELECT invitee_email FROM invitations", String.class))
			.isEqualTo("invitee@example.com");
	}

	static Stream<Arguments> invalidEmails() {
		String tooLong = "a".repeat(64) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(59) + ".com";
		return Stream.of(arguments("{}", "Email không được để trống"),
				arguments(emailJson(null), "Email không được để trống"),
				arguments(emailJson(""), "Email không được để trống"),
				arguments(emailJson("   "), "Email không được để trống"),
				arguments(emailJson("khong-phai-email"), "Email không đúng định dạng"),
				arguments(emailJson(tooLong), "Email tối đa 255 ký tự"));
	}

	/** UC04 bước 4: email trống hoặc sai định dạng thì báo lỗi ở ô email, không lưu gì. */
	@ParameterizedTest
	@MethodSource("invalidEmails")
	void invalidEmailReturns400WithFieldError(String requestBody, String message) throws Exception {
		this.mockMvc.perform(invite(this.leader, this.group.getId(), requestBody))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("email"))
			.andExpect(jsonPath("$.errors[0].message").value(message));
		assertThat(this.invitationRepository.count()).isZero();
	}

	/** Issue này chỉ mời được email đã có tài khoản; mời người chưa có tài khoản thuộc #34. */
	@Test
	void unregisteredEmailReturns400WithFieldError() throws Exception {
		this.mockMvc.perform(invite(this.leader, this.group.getId(), emailJson("chua-dang-ky@example.com")))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("email"))
			.andExpect(jsonPath("$.errors[0].message").value("Email này chưa đăng ký tài khoản"));
		assertThat(this.invitationRepository.count()).isZero();
	}

	@Test
	void invitingExistingMemberReturns409() throws Exception {
		this.mockMvc.perform(invite(this.leader, this.group.getId(), emailJson("member@example.com")))
			.andExpect(status().isConflict())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("ALREADY_MEMBER"))
			.andExpect(jsonPath("$.detail").value("Người này đã là thành viên của nhóm"))
			.andExpect(jsonPath("$.errors").doesNotExist());
		assertThat(this.invitationRepository.count()).isZero();
	}

	@Test
	void leaderInvitingSelfReturns409() throws Exception {
		this.mockMvc.perform(invite(this.leader, this.group.getId(), emailJson("LEADER@example.com")))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ALREADY_MEMBER"));
		assertThat(this.invitationRepository.count()).isZero();
	}

	/** Mời lại khi lời mời trước còn đang chờ, kể cả viết email khác hoa thường. */
	@Test
	void duplicatePendingInvitationReturns409() throws Exception {
		inviteVia(this.leader, this.group.getId(), "invitee@example.com");

		this.mockMvc.perform(invite(this.leader, this.group.getId(), emailJson("Invitee@Example.com")))
			.andExpect(status().isConflict())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("INVITATION_ALREADY_PENDING"))
			.andExpect(jsonPath("$.detail").value("Người này đang có lời mời chờ xác nhận trong nhóm"));
		assertThat(this.invitationRepository.count()).isEqualTo(1);
	}

	/** Lời mời đang chờ ở nhóm khác không chặn việc mời vào nhóm này. */
	@Test
	void pendingInvitationOfAnotherGroupDoesNotBlock() throws Exception {
		inviteVia(this.otherLeader, this.otherGroup.getId(), "invitee@example.com");

		this.mockMvc.perform(invite(this.leader, this.group.getId(), emailJson("invitee@example.com")))
			.andExpect(status().isCreated());
	}

	@Test
	void canReinviteAfterDecline() throws Exception {
		long firstId = inviteVia(this.leader, this.group.getId(), "invitee@example.com");
		this.mockMvc.perform(respond(this.invitee, firstId, "decline")).andExpect(status().isNoContent());

		long secondId = inviteVia(this.leader, this.group.getId(), "invitee@example.com");

		assertThat(secondId).isNotEqualTo(firstId);
		assertThat(statusOf(firstId)).isEqualTo("DECLINED");
		assertThat(statusOf(secondId)).isEqualTo("PENDING");
	}

	/** Người đã vào nhóm rồi bị Trưởng nhóm loại (#14) được mời lại. */
	@Test
	void canReinviteAfterRemovedFromGroup() throws Exception {
		long firstId = inviteVia(this.leader, this.group.getId(), "invitee@example.com");
		this.mockMvc.perform(respond(this.invitee, firstId, "accept")).andExpect(status().isOk());
		this.mockMvc
			.perform(delete("/api/groups/{groupId}/members/{userId}", this.group.getId(), this.invitee.getId())
				.header(AUTHORIZATION, bearerTokenOf(this.leader)))
			.andExpect(status().isNoContent());

		long secondId = inviteVia(this.leader, this.group.getId(), "invitee@example.com");

		assertThat(statusOf(firstId)).isEqualTo("ACCEPTED");
		assertThat(statusOf(secondId)).isEqualTo("PENDING");
	}

	/**
	 * QĐ03, UC04 kịch bản 4a: thành viên thường không mời được. Quyền được kiểm tra trước email, nên thành viên thường
	 * cũng không dò được email nào đã đăng ký.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "invitee@example.com", "chua-dang-ky@example.com" })
	void memberInvitingReturns403(String email) throws Exception {
		this.mockMvc.perform(invite(this.member, this.group.getId(), emailJson(email)))
			.andExpect(status().isForbidden())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		assertThat(this.invitationRepository.count()).isZero();
	}

	/** QĐ04: người ngoài nhóm nhận đúng lỗi như khi nhóm không tồn tại. */
	@ParameterizedTest
	@ValueSource(strings = { "invitee@example.com", "chua-dang-ky@example.com" })
	void outsiderInvitingGetsSameNotFoundAsMissingGroup(String email) throws Exception {
		long missingGroupId = this.group.getId() + this.otherGroup.getId() + 1000;

		String outsiderBody = this.mockMvc.perform(invite(this.outsider, this.group.getId(), emailJson(email)))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(outsiderBody).doesNotContain("Đồ án Công nghệ phần mềm");

		this.mockMvc.perform(invite(this.outsider, missingGroupId, emailJson(email)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
		assertThat(this.invitationRepository.count()).isZero();
	}

	/** Truy cập chéo nhóm (#12): Trưởng nhóm của nhóm khác không mời được vào nhóm này. */
	@Test
	void leaderOfAnotherGroupInvitingReturns404() throws Exception {
		this.mockMvc.perform(invite(this.otherLeader, this.group.getId(), emailJson("invitee@example.com")))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
		assertThat(this.invitationRepository.count()).isZero();
	}

	@Test
	void nonNumericGroupIdOrMalformedJsonReturns400() throws Exception {
		this.mockMvc
			.perform(post("/api/groups/abc/invitations").header(AUTHORIZATION, bearerTokenOf(this.leader))
				.contentType(MediaType.APPLICATION_JSON)
				.content(emailJson("invitee@example.com")))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));

		this.mockMvc.perform(invite(this.leader, this.group.getId(), "{\"email\": "))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
		assertThat(this.invitationRepository.count()).isZero();
	}

	// ---------------------------------------------------------------- GET /api/invitations

	/**
	 * UC05 bước 1 đến 3: chỉ lời mời đang chờ gửi tới email của chính người gọi, mới nhất đứng đầu. Lời mời mới hơn
	 * được lưu trước (id nhỏ hơn), để chứng minh danh sách xếp theo thời điểm gửi chứ không theo id.
	 */
	@Test
	void listReturnsOnlyOwnPendingInvitationsNewestFirst() throws Exception {
		Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
		Invitation newer = this.invitationRepository.save(new Invitation(this.otherGroup, this.otherLeader,
				"invitee@example.com", now.minus(1, ChronoUnit.DAYS), TTL));
		Invitation older = this.invitationRepository
			.save(new Invitation(this.group, this.leader, "invitee@example.com", now.minus(2, ChronoUnit.DAYS), TTL));
		// Không có trong danh sách: lời mời đã từ chối (dù mới nhất) và lời mời gửi tới người khác
		Invitation declined = new Invitation(this.group, this.leader, "invitee@example.com", now, TTL);
		declined.decline();
		this.invitationRepository.save(declined);
		this.invitationRepository.save(new Invitation(this.group, this.leader, "outsider@example.com", now, TTL));

		this.mockMvc.perform(get(INVITATIONS_PATH).header(AUTHORIZATION, bearerTokenOf(this.invitee)))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$", hasSize(2)))
			.andExpect(jsonPath("$[0].id").value(newer.getId()))
			.andExpect(jsonPath("$[1].id").value(older.getId()))
			// Đúng các trường của hợp đồng
			.andExpect(jsonPath("$[0].*", hasSize(5)))
			.andExpect(jsonPath("$[0].group.*", hasSize(3)))
			.andExpect(jsonPath("$[0].inviter.*", hasSize(2)))
			.andExpect(jsonPath("$[0].group.id").value(this.otherGroup.getId()))
			.andExpect(jsonPath("$[0].group.name").value("Nhóm khác"))
			.andExpect(jsonPath("$[0].group.description").value(nullValue()))
			.andExpect(jsonPath("$[0].inviter.id").value(this.otherLeader.getId()))
			.andExpect(jsonPath("$[0].inviter.fullName").value("Võ Thị Lan"))
			.andExpect(jsonPath("$[0].sentAt").value(now.minus(1, ChronoUnit.DAYS).toString()))
			.andExpect(jsonPath("$[0].expiresAt").value(now.minus(1, ChronoUnit.DAYS).plus(TTL).toString()))
			.andExpect(jsonPath("$[1].group.id").value(this.group.getId()))
			.andExpect(jsonPath("$[1].group.name").value("Đồ án Công nghệ phần mềm"))
			.andExpect(jsonPath("$[1].group.description").value("Không gian làm việc môn học SE104"))
			.andExpect(jsonPath("$[1].inviter.fullName").value("Trần Hoàng Nam"))
			.andExpect(jsonPath("$[1].sentAt", matchesPattern(ISO_UTC_SECONDS)));
	}

	@Test
	void listWithoutInvitationsIsEmptyArray() throws Exception {
		inviteVia(this.leader, this.group.getId(), "invitee@example.com");

		this.mockMvc.perform(get(INVITATIONS_PATH).header(AUTHORIZATION, bearerTokenOf(this.outsider)))
			.andExpect(status().isOk())
			.andExpect(content().json("[]"));
	}

	/** Token còn hạn nhưng tài khoản không còn: trả 401 như {@code GET /api/users/me}, không phải 500. */
	@Test
	void listWithTokenOfDeletedAccountReturns401() throws Exception {
		String token = bearerTokenOf(this.outsider);
		this.userRepository.delete(this.outsider);

		this.mockMvc.perform(get(INVITATIONS_PATH).header(AUTHORIZATION, token))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	// ---------------------------------------------------------------- POST /api/invitations/{id}/accept|decline

	/** UC05 bước 4, 5: vào nhóm với vai trò MEMBER, lời mời chuyển sang ACCEPTED, nhóm có trong danh sách nhóm. */
	@Test
	void acceptAddsMemberAndGroupAppearsInMyGroups() throws Exception {
		long invitationId = inviteVia(this.leader, this.group.getId(), "invitee@example.com");

		this.mockMvc.perform(respond(this.invitee, invitationId, "accept"))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			// Nhóm theo dạng ở mục 1 của docs/api/groups.md
			.andExpect(jsonPath("$.*", hasSize(6)))
			.andExpect(jsonPath("$.id").value(this.group.getId()))
			.andExpect(jsonPath("$.name").value("Đồ án Công nghệ phần mềm"))
			.andExpect(jsonPath("$.description").value("Không gian làm việc môn học SE104"))
			.andExpect(jsonPath("$.myRole").value("MEMBER"))
			.andExpect(jsonPath("$.memberCount").value(3))
			.andExpect(jsonPath("$.createdAt", matchesPattern(ISO_UTC_SECONDS)));

		assertThat(statusOf(invitationId)).isEqualTo("ACCEPTED");
		assertThat(this.groupMemberRepository.findRole(this.group.getId(), this.invitee.getId()))
			.contains(GroupRole.MEMBER);

		this.mockMvc.perform(get("/api/groups").header(AUTHORIZATION, bearerTokenOf(this.invitee)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$", hasSize(1)))
			.andExpect(jsonPath("$[0].id").value(this.group.getId()))
			.andExpect(jsonPath("$[0].myRole").value("MEMBER"));
		this.mockMvc.perform(get(INVITATIONS_PATH).header(AUTHORIZATION, bearerTokenOf(this.invitee)))
			.andExpect(status().isOk())
			.andExpect(content().json("[]"));
	}

	/** UC05 kịch bản 4a: lời mời chuyển sang DECLINED, không vào nhóm. */
	@Test
	void declineMarksDeclinedWithoutJoining() throws Exception {
		long invitationId = inviteVia(this.leader, this.group.getId(), "invitee@example.com");

		this.mockMvc.perform(respond(this.invitee, invitationId, "decline"))
			.andExpect(status().isNoContent())
			.andExpect(content().string(""));

		assertThat(statusOf(invitationId)).isEqualTo("DECLINED");
		assertThat(this.groupMemberRepository.findRole(this.group.getId(), this.invitee.getId())).isEmpty();
		this.mockMvc.perform(get("/api/groups").header(AUTHORIZATION, bearerTokenOf(this.invitee)))
			.andExpect(status().isOk())
			.andExpect(content().json("[]"));
		this.mockMvc.perform(get(INVITATIONS_PATH).header(AUTHORIZATION, bearerTokenOf(this.invitee)))
			.andExpect(status().isOk())
			.andExpect(content().json("[]"));
	}

	/**
	 * UC05 kịch bản 2a (sai tài khoản): lời mời của người khác trả đúng lỗi như lời mời không tồn tại, kể cả với
	 * chính Trưởng nhóm đã gửi lời mời.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "accept", "decline" })
	void respondingToOthersInvitationGetsSameNotFoundAsMissingInvitation(String action) throws Exception {
		long invitationId = inviteVia(this.leader, this.group.getId(), "invitee@example.com");
		long missingId = invitationId + 1000;

		for (User caller : new User[] { this.outsider, this.leader, this.member }) {
			String body = this.mockMvc.perform(respond(caller, invitationId, action))
				.andExpect(status().isNotFound())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.detail").value("Không tìm thấy lời mời"))
				.andReturn()
				.getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
			assertThat(body).doesNotContain("Đồ án Công nghệ phần mềm").doesNotContain("invitee@example.com");
		}
		this.mockMvc.perform(respond(this.invitee, missingId, action))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy lời mời"));

		assertThat(statusOf(invitationId)).isEqualTo("PENDING");
		assertThat(this.groupMemberRepository.findRole(this.group.getId(), this.outsider.getId())).isEmpty();
	}

	/** Lời mời đã xử lý thì không phản hồi lại được; bấm "Tham gia nhóm" hai lần không tạo hai dòng thành viên. */
	@Test
	void respondingToProcessedInvitationReturns409() throws Exception {
		long acceptedId = inviteVia(this.leader, this.group.getId(), "invitee@example.com");
		this.mockMvc.perform(respond(this.invitee, acceptedId, "accept")).andExpect(status().isOk());

		for (String action : new String[] { "accept", "decline" }) {
			this.mockMvc.perform(respond(this.invitee, acceptedId, action))
				.andExpect(status().isConflict())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.code").value("INVITATION_NOT_PENDING"))
				.andExpect(jsonPath("$.detail").value("Lời mời đã được xử lý hoặc đã bị thu hồi"));
		}
		assertThat(statusOf(acceptedId)).isEqualTo("ACCEPTED");
		assertThat(memberRowsOf(this.invitee)).isEqualTo(1);

		long declinedId = inviteVia(this.otherLeader, this.otherGroup.getId(), "invitee@example.com");
		this.mockMvc.perform(respond(this.invitee, declinedId, "decline")).andExpect(status().isNoContent());
		for (String action : new String[] { "accept", "decline" }) {
			this.mockMvc.perform(respond(this.invitee, declinedId, action))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVITATION_NOT_PENDING"));
		}
		assertThat(statusOf(declinedId)).isEqualTo("DECLINED");
		assertThat(this.groupMemberRepository.findRole(this.otherGroup.getId(), this.invitee.getId())).isEmpty();
	}

	/**
	 * Phòng hờ: lời mời gửi tới người đã là thành viên (API gửi lời mời không cho phép, nên tạo thẳng trong CSDL).
	 * Báo lỗi rõ ràng thay vì lỗi 500 do ràng buộc UNIQUE của {@code group_members}; lời mời giữ nguyên.
	 */
	@Test
	void acceptingWhileAlreadyMemberReturns409() throws Exception {
		Invitation invitation = this.invitationRepository
			.save(new Invitation(this.group, this.leader, "member@example.com", Instant.now(), TTL));

		this.mockMvc.perform(respond(this.member, invitation.getId(), "accept"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ALREADY_MEMBER"))
			.andExpect(jsonPath("$.detail").value("Bạn đã là thành viên của nhóm này"));

		assertThat(statusOf(invitation.getId())).isEqualTo("PENDING");
		assertThat(memberRowsOf(this.member)).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "accept", "decline" })
	void nonNumericInvitationIdReturns400(String action) throws Exception {
		this.mockMvc
			.perform(post(INVITATIONS_PATH + "/abc/" + action).header(AUTHORIZATION, bearerTokenOf(this.invitee)))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("BAD_REQUEST"));
	}

	// ---------------------------------------------------------------- Chung

	static Stream<MockHttpServletRequestBuilder> requestsWithoutToken() {
		return Stream.of(
				post("/api/groups/1/invitations").contentType(MediaType.APPLICATION_JSON)
					.content(emailJson("invitee@example.com")),
				get(INVITATIONS_PATH), post(INVITATIONS_PATH + "/1/accept"), post(INVITATIONS_PATH + "/1/decline"),
				get("/api/groups/1/invitations"), post("/api/groups/1/invitations/1/revoke"));
	}

	@ParameterizedTest
	@MethodSource("requestsWithoutToken")
	void requestWithoutTokenReturns401(MockHttpServletRequestBuilder request) throws Exception {
		this.mockMvc.perform(request)
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		assertThat(this.invitationRepository.count()).isZero();
	}

	// ---------------------------------------------------------------- Tiện ích

	private MockHttpServletRequestBuilder invite(User caller, long groupId, String requestBody) {
		return post("/api/groups/{groupId}/invitations", groupId).header(AUTHORIZATION, bearerTokenOf(caller))
			.contentType(MediaType.APPLICATION_JSON)
			.content(requestBody);
	}

	/** Gửi lời mời qua API, trả id lời mời. */
	private long inviteVia(User caller, long groupId, String email) throws Exception {
		String body = this.mockMvc.perform(invite(caller, groupId, emailJson(email)))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		return ((Number) JsonPath.read(body, "$.id")).longValue();
	}

	private MockHttpServletRequestBuilder respond(User caller, long invitationId, String action) {
		return post(INVITATIONS_PATH + "/{invitationId}/" + action, invitationId).header(AUTHORIZATION,
				bearerTokenOf(caller));
	}

	private String statusOf(long invitationId) {
		return this.jdbcTemplate.queryForObject("SELECT status FROM invitations WHERE id = ?", String.class,
				invitationId);
	}

	private int memberRowsOf(User user) {
		Integer count = this.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM group_members WHERE user_id = ?",
				Integer.class, user.getId());
		return (count != null) ? count : 0;
	}

	private String bearerTokenOf(User user) {
		return "Bearer " + this.jwtTokenService.issueAccessToken(user).getTokenValue();
	}

	private static String emailJson(String email) {
		return "{\"email\": " + ((email != null) ? "\"" + email + "\"" : "null") + "}";
	}

}
