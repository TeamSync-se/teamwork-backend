package com.teamwork.backend.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.task.dto.UpdateTaskRequest;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Kiểm thử tích hợp cho API tạo nhiệm vụ ({@code POST /api/groups/{groupId}/tasks}), sửa thông tin nhiệm vụ
 * ({@code PATCH /api/groups/{groupId}/tasks/{taskId}}) và phân công lại người phụ trách
 * ({@code PATCH /api/groups/{groupId}/tasks/{taskId}/assignee}) trên PostgreSQL 17, Spring Security và dữ liệu nhóm thật.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TaskControllerTests {

	private static final TimeZone TEST_TIME_ZONE = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");

	private static TimeZone originalTimeZone;

	private static final String ISO_UTC_SECONDS = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z";

	private static final String ISO_UTC_TASK_TIMESTAMP = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d{1,6})?Z";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private TaskRepository taskRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private JwtTokenService jwtTokenService;

	@MockitoSpyBean
	private Clock clock;

	@Autowired
	private TaskService taskService;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private User leader;

	private User member;

	private User otherGroupLeader;

	private User outsider;

	private WorkGroup groupA;

	private WorkGroup groupB;

	private GroupMember memberMembershipInGroupA;

	@BeforeAll
	static void useIanaTimeZone() {
		originalTimeZone = TimeZone.getDefault();
		TimeZone.setDefault(TEST_TIME_ZONE);
	}

	@AfterAll
	static void restoreTimeZone() {
		TimeZone.setDefault(originalTimeZone);
	}

	@BeforeEach
	void setUpFixtures() {
		cleanDatabase();
		this.leader = this.userRepository.save(new User("Nguyễn Minh Tuấn", "leader@example.com", "$2a$10$hash1"));
		this.member = this.userRepository.save(new User("Phạm Đức An", "member@example.com", "$2a$10$hash2"));
		this.otherGroupLeader = this.userRepository
			.save(new User("Trần Hoàng Nam", "other-leader@example.com", "$2a$10$hash3"));
		this.outsider = this.userRepository.save(new User("Lê Thu Hà", "outsider@example.com", "$2a$10$hash4"));

		this.groupA = this.workGroupRepository.save(new WorkGroup("Nhóm CNPM", "Nhóm phát triển chính"));
		this.groupB = this.workGroupRepository.save(new WorkGroup("Nhóm phụ", "Nhóm kiểm thử cách ly"));

		this.groupMemberRepository.save(new GroupMember(this.groupA, this.leader, GroupRole.LEADER));
		this.memberMembershipInGroupA = this.groupMemberRepository
			.save(new GroupMember(this.groupA, this.member, GroupRole.MEMBER));

		// leader là MEMBER trong groupB để kiểm chứng vai trò gắn riêng từng nhóm
		this.groupMemberRepository.save(new GroupMember(this.groupB, this.otherGroupLeader, GroupRole.LEADER));
		this.groupMemberRepository.save(new GroupMember(this.groupB, this.leader, GroupRole.MEMBER));
	}

	/** Xóa đúng thứ tự khóa ngoại để các lớp test dùng chung CSDL không bị lỗi ràng buộc trên {@code users}. */
	@AfterEach
	void cleanDatabase() {
		this.taskRepository.deleteAllInBatch();
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	// ---------------------------------------------------------------- POST /api/groups/{groupId}/tasks

	@Test
	void createTaskAsLeaderReturns201AndPersistsTask() throws Exception {
		LocalDate today = LocalDate.now(this.clock);
		String body = """
				{
				  "title": "  Thiết kế giao diện đăng nhập  ",
				  "description": "  Xây dựng màn hình theo Slate Design.  ",
				  "dueDate": "%s",
				  "assigneeId": %d
				}
				""".formatted(today, this.member.getId());

		String responseBody = this.mockMvc
			.perform(postJson(tasksPath(this.groupA.getId()), this.leader, body))
			.andExpect(status().isCreated())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.id").isNumber())
			.andExpect(jsonPath("$.groupId").value(this.groupA.getId()))
			.andExpect(jsonPath("$.title").value("Thiết kế giao diện đăng nhập"))
			.andExpect(jsonPath("$.description").value("Xây dựng màn hình theo Slate Design."))
			.andExpect(jsonPath("$.status").value("TODO"))
			.andExpect(jsonPath("$.dueDate").value(today.toString()))
			.andExpect(jsonPath("$.assignee.id").value(this.member.getId()))
			.andExpect(jsonPath("$.assignee.fullName").value("Phạm Đức An"))
			.andExpect(jsonPath("$.creator.id").value(this.leader.getId()))
			.andExpect(jsonPath("$.creator.fullName").value("Nguyễn Minh Tuấn"))
			.andExpect(jsonPath("$.createdAt").value(matchesPattern(ISO_UTC_TASK_TIMESTAMP)))
			.andExpect(jsonPath("$.updatedAt").value(matchesPattern(ISO_UTC_TASK_TIMESTAMP)))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		String createdAt = JsonPath.read(responseBody, "$.createdAt");
		String updatedAt = JsonPath.read(responseBody, "$.updatedAt");
		assertThat(updatedAt).isEqualTo(createdAt);

		Number taskId = JsonPath.read(responseBody, "$.id");
		Task saved = this.taskRepository.findById(taskId.longValue()).orElseThrow();
		assertThat(saved.getGroupId()).isEqualTo(this.groupA.getId());
		assertThat(saved.getTitle()).isEqualTo("Thiết kế giao diện đăng nhập");
		assertThat(saved.getDescription()).isEqualTo("Xây dựng màn hình theo Slate Design.");
		assertThat(saved.getStatus()).isEqualTo(TaskStatus.TODO);
		assertThat(saved.getDueDate()).isEqualTo(today);
		assertThat(saved.getAssigneeId()).isEqualTo(this.member.getId());
		assertThat(saved.getCreatorId()).isEqualTo(this.leader.getId());
	}

	@Test
	void createTaskSelfAssignAndBlankDescriptionStoresNullDescription() throws Exception {
		LocalDate future = LocalDate.now(this.clock).plusDays(5);
		String maxTitle = "  " + "a".repeat(255) + "  ";
		String body = """
				{
				  "title": "%s",
				  "description": "   ",
				  "dueDate": "%s",
				  "assigneeId": %d
				}
				""".formatted(maxTitle, future, this.leader.getId());

		this.mockMvc
			.perform(postJson(tasksPath(this.groupA.getId()), this.leader, body))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.title").value("a".repeat(255)))
			.andExpect(jsonPath("$.description").value(nullValue()))
			.andExpect(jsonPath("$.assignee.id").value(this.leader.getId()))
			.andExpect(jsonPath("$.creator.id").value(this.leader.getId()));
	}

	@Test
	void createTaskCountsUnicodeCodePointsAfterStrippingTitle() throws Exception {
		String title = "a".repeat(254) + "😀";
		String path = tasksPath(this.groupA.getId());
		String body = """
				{"title": "  %s  ", "dueDate": "%s", "assigneeId": %d}
				""";
		LocalDate dueDate = LocalDate.now(this.clock).plusDays(1);

		this.mockMvc.perform(postJson(path, this.leader, body.formatted(title, dueDate, this.member.getId())))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.title").value(title));

		this.mockMvc.perform(postJson(path, this.leader, body.formatted(title + "a", dueDate, this.member.getId())))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[*].field").value(hasItem("title")));

		assertThat(this.taskRepository.findAll()).extracting(Task::getTitle).containsExactly(title);
	}

	@Test
	void createTaskUnauthenticatedReturns401() throws Exception {
		String body = """
				{"title": "Nhiệm vụ", "dueDate": "2026-12-20", "assigneeId": %d}
				""".formatted(this.member.getId());

		this.mockMvc
			.perform(post(tasksPath(this.groupA.getId())).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpectAll(problem(401, "UNAUTHORIZED", CommonErrorCode.UNAUTHORIZED.defaultMessage(),
					tasksPath(this.groupA.getId())))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@ParameterizedTest
	@MethodSource("invalidCreateSyntaxPayloads")
	void createTaskMalformedOrWrongTypeReturns400BadRequestWithoutErrors(String body) throws Exception {
		this.mockMvc
			.perform(postJson(tasksPath(this.groupA.getId()), this.leader, body))
			.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(),
					tasksPath(this.groupA.getId())))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	static Stream<String> invalidCreateSyntaxPayloads() {
		return Stream.of("{\"title\": ", """
				{"title": 123, "dueDate": "2026-12-20", "assigneeId": 2}
				""", """
				{"title": "Hợp lệ", "description": false, "dueDate": "2026-12-20", "assigneeId": 2}
				""", """
				{"title": "Hợp lệ", "dueDate": "2026/12/20", "assigneeId": 2}
				""", """
				{"title": "Hợp lệ", "dueDate": "2026-02-30", "assigneeId": 2}
				""", """
				{"title": "Hợp lệ", "dueDate": 20261220, "assigneeId": 2}
				""", """
				{"title": "Hợp lệ", "dueDate": "2026-12-20", "assigneeId": "2"}
				""");
	}

	@Test
	void createTaskNonNumericGroupIdReturns400BadRequest() throws Exception {
		this.mockMvc
			.perform(postJson("/api/groups/khong-phai-so/tasks", this.leader, "{}"))
			.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(),
					"/api/groups/khong-phai-so/tasks"))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void createTaskStaticValidationErrorsRunBeforeMembershipCheck() throws Exception {
		String missingAll = """
				{"title": "   ", "dueDate": null, "assigneeId": null}
				""";

		// Gọi bằng outsider để khóa thứ tự: 400 validation tĩnh -> 404 -> 403
		this.mockMvc
			.perform(postJson(tasksPath(this.groupA.getId()), this.outsider, missingAll))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(),
					tasksPath(this.groupA.getId())))
			.andExpect(jsonPath("$.errors", hasSize(3)))
			.andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("title", "dueDate", "assigneeId")));

		String overMax = """
				{"title": "%s", "dueDate": "%s", "assigneeId": %d}
				""".formatted("x".repeat(256), LocalDate.now(this.clock).plusDays(1), this.member.getId());
		this.mockMvc
			.perform(postJson(tasksPath(this.groupA.getId()), this.leader, overMax))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(),
					tasksPath(this.groupA.getId())))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("title"));
	}

	@Test
	void createTaskAsOutsiderOrMissingGroupReturns404BeforeBusinessValidation() throws Exception {
		LocalDate pastDate = LocalDate.now(this.clock).minusDays(2);
		String bodyWithInvalidBusinessValues = """
				{"title": "Kiểm tra thứ tự", "dueDate": "%s", "assigneeId": 999999}
				""".formatted(pastDate);

		this.mockMvc
			.perform(postJson(tasksPath(this.groupA.getId()), this.outsider, bodyWithInvalidBusinessValues))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", tasksPath(this.groupA.getId())))
			.andExpect(jsonPath("$.errors").doesNotExist());

		long missingGroupId = this.groupB.getId() + 9999L;
		this.mockMvc
			.perform(postJson(tasksPath(missingGroupId), this.leader, bodyWithInvalidBusinessValues))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", tasksPath(missingGroupId)))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void createTaskAsMemberReturns403BeforeBusinessValidation() throws Exception {
		LocalDate pastDate = LocalDate.now(this.clock).minusDays(2);
		String bodyWithInvalidBusinessValues = """
				{"title": "Thăm dò assigneeId", "dueDate": "%s", "assigneeId": %d}
				""".formatted(pastDate, this.outsider.getId());

		// member thuộc groupA nhưng không phải LEADER
		this.mockMvc
			.perform(postJson(tasksPath(this.groupA.getId()), this.member, bodyWithInvalidBusinessValues))
			.andExpectAll(problem(403, "FORBIDDEN", "Chỉ Trưởng nhóm được thực hiện thao tác này",
					tasksPath(this.groupA.getId())))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// leader là LEADER của groupA nhưng chỉ là MEMBER trong groupB
		this.mockMvc
			.perform(postJson(tasksPath(this.groupB.getId()), this.leader, bodyWithInvalidBusinessValues))
			.andExpectAll(problem(403, "FORBIDDEN", "Chỉ Trưởng nhóm được thực hiện thao tác này",
					tasksPath(this.groupB.getId())))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void createTaskAggregatesBusinessValidationErrorsOnDueDateAndAssigneeId() throws Exception {
		LocalDate pastDate = LocalDate.now(this.clock).minusDays(1);
		String bothInvalid = """
				{"title": "Nhiệm vụ lỗi nghiệp vụ", "dueDate": "%s", "assigneeId": %d}
				""".formatted(pastDate, this.otherGroupLeader.getId());

		this.mockMvc
			.perform(postJson(tasksPath(this.groupA.getId()), this.leader, bothInvalid))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(),
					tasksPath(this.groupA.getId())))
			.andExpect(jsonPath("$.errors", hasSize(2)))
			.andExpect(jsonPath("$.errors[?(@.field == 'dueDate')].message",
					hasItem("Hạn chót không được ở trong quá khứ")))
			.andExpect(jsonPath("$.errors[?(@.field == 'assigneeId')].message",
					hasItem("Người phụ trách phải là thành viên của nhóm")));

		String nonexistentAssignee = """
				{"title": "Người phụ trách không tồn tại", "dueDate": "%s", "assigneeId": 999999}
				""".formatted(LocalDate.now(this.clock).plusDays(2));
		this.mockMvc
			.perform(postJson(tasksPath(this.groupA.getId()), this.leader, nonexistentAssignee))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(),
					tasksPath(this.groupA.getId())))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("assigneeId"));

		assertThat(this.taskRepository.count()).isZero();
	}

	// ---------------------------------------------------------------- PATCH /api/groups/{groupId}/tasks/{taskId}

	@Test
	void updateTaskInSameSecondPreservesFractionalTimeInResponseAndDatabase() throws Exception {
		Instant createdAt = Instant.parse("2026-11-30T09:15:45.100123Z");
		Instant updatedAt = Instant.parse("2026-11-30T09:15:45.800789Z");
		doReturn(createdAt).when(this.clock).instant();
		String body = """
				{"title": "Tiêu đề ban đầu", "dueDate": "%s", "assigneeId": %d}
				""".formatted(LocalDate.now(this.clock).plusDays(1), this.member.getId());

		String responseBody = this.mockMvc.perform(postJson(tasksPath(this.groupA.getId()), this.leader, body))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.createdAt").value(createdAt.toString()))
			.andExpect(jsonPath("$.updatedAt").value(createdAt.toString()))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		Number taskId = JsonPath.read(responseBody, "$.id");

		doReturn(updatedAt).when(this.clock).instant();
		this.mockMvc.perform(patchJson(taskPath(this.groupA.getId(), taskId.longValue()), this.leader, """
				{"title": "Tiêu đề đã sửa"}
				"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.title").value("Tiêu đề đã sửa"))
			.andExpect(jsonPath("$.createdAt").value(createdAt.toString()))
			.andExpect(jsonPath("$.updatedAt").value(updatedAt.toString()));

		Task saved = this.taskRepository.findById(taskId.longValue()).orElseThrow();
		assertThat(saved.getTitle()).isEqualTo("Tiêu đề đã sửa");
		assertThat(saved.getCreatedAt()).isEqualTo(createdAt);
		assertThat(saved.getUpdatedAt()).isEqualTo(updatedAt).isAfter(saved.getCreatedAt());
	}

	@Test
	void updateTaskCountsUnicodeCodePointsAfterStrippingTitle() throws Exception {
		String title = "a".repeat(254) + "😀";
		Task existing = this.taskRepository.save(new Task(this.groupA.getId(), "Tiêu đề ban đầu", null,
				LocalDate.now(this.clock).plusDays(1), this.member.getId(), this.leader.getId(), Instant.now(this.clock)));
		String path = taskPath(this.groupA.getId(), existing.getId());
		String body = """
				{"title": "  %s  "}
				""";

		this.mockMvc.perform(patchJson(path, this.leader, body.formatted(title)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.title").value(title));

		this.mockMvc.perform(patchJson(path, this.leader, body.formatted(title + "a")))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[*].field").value(hasItem("title")));

		assertThat(this.taskRepository.findById(existing.getId()).orElseThrow().getTitle()).isEqualTo(title);
	}

	@Test
	void updateTaskSupportsPartialUpdatesAndClearsDescription() throws Exception {
		LocalDate initialDueDate = LocalDate.now(this.clock).plusDays(3);
		Instant olderInstant = Instant.now(this.clock).minusSeconds(120).truncatedTo(ChronoUnit.SECONDS);
		Task existing = this.taskRepository.save(new Task(this.groupA.getId(), "Tiêu đề ban đầu", "Mô tả ban đầu",
				initialDueDate, this.member.getId(), this.leader.getId(), olderInstant));

		// 1. Chỉ sửa title -> giữ nguyên description, dueDate và các trường khác
		String path = taskPath(this.groupA.getId(), existing.getId());
		this.mockMvc
			.perform(patchJson(path, this.leader, """
					{"title": "  Tiêu đề đã sửa  "}
					"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(existing.getId()))
			.andExpect(jsonPath("$.groupId").value(this.groupA.getId()))
			.andExpect(jsonPath("$.title").value("Tiêu đề đã sửa"))
			.andExpect(jsonPath("$.description").value("Mô tả ban đầu"))
			.andExpect(jsonPath("$.status").value("TODO"))
			.andExpect(jsonPath("$.dueDate").value(initialDueDate.toString()))
			.andExpect(jsonPath("$.assignee.id").value(this.member.getId()))
			.andExpect(jsonPath("$.creator.id").value(this.leader.getId()))
			.andExpect(jsonPath("$.createdAt").value(olderInstant.toString()))
			.andExpect(jsonPath("$.updatedAt").value(matchesPattern(ISO_UTC_TASK_TIMESTAMP)));

		Task afterTitlePatch = this.taskRepository.findById(existing.getId()).orElseThrow();
		assertThat(afterTitlePatch.getUpdatedAt()).isAfter(olderInstant);

		// 2. Xóa description bằng null và sửa dueDate
		LocalDate newDueDate = LocalDate.now(this.clock).plusDays(7);
		this.mockMvc
			.perform(patchJson(path, this.leader, """
					{"description": null, "dueDate": "%s"}
					""".formatted(newDueDate)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.title").value("Tiêu đề đã sửa"))
			.andExpect(jsonPath("$.description").value(nullValue()))
			.andExpect(jsonPath("$.dueDate").value(newDueDate.toString()));

		// 3. Ghi lại description rồi xóa tiếp bằng chuỗi chỉ toàn khoảng trắng
		this.mockMvc
			.perform(patchJson(path, this.leader, """
					{"description": "  Mô tả mới  "}
					"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.description").value("Mô tả mới"));

		this.mockMvc
			.perform(patchJson(path, this.leader, """
					{"description": "   "}
					"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.description").value(nullValue()));
	}

	@Test
	void updateTaskSucceedsWhenPastDueDateOmittedAndOldAssigneeLeftGroup() throws Exception {
		LocalDate pastDueDate = LocalDate.now(this.clock).minusDays(4);
		Task existing = this.taskRepository.save(new Task(this.groupA.getId(), "Nhiệm vụ cũ", "Mô tả cũ", pastDueDate,
				this.member.getId(), this.leader.getId(), Instant.now(this.clock).minusSeconds(300)));

		// Người phụ trách cũ đã rời khỏi nhóm trước khi sửa tiêu đề
		this.groupMemberRepository.delete(this.memberMembershipInGroupA);

		String path = taskPath(this.groupA.getId(), existing.getId());
		this.mockMvc
			.perform(patchJson(path, this.leader, """
					{"title": "Cập nhật khi quá hạn và assignee đã rời nhóm"}
					"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.title").value("Cập nhật khi quá hạn và assignee đã rời nhóm"))
			.andExpect(jsonPath("$.dueDate").value(pastDueDate.toString()))
			.andExpect(jsonPath("$.assignee.id").value(this.member.getId()))
			.andExpect(jsonPath("$.assignee.fullName").value("Phạm Đức An"));
	}

	@Test
	void updateTaskUnauthenticatedReturns401() throws Exception {
		String path = taskPath(this.groupA.getId(), 1L);
		this.mockMvc
			.perform(patch(path).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Sửa\"}"))
			.andExpectAll(problem(401, "UNAUTHORIZED", CommonErrorCode.UNAUTHORIZED.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@ParameterizedTest
	@MethodSource("invalidUpdateSyntaxPayloads")
	void updateTaskMalformedOrWrongTypeReturns400BadRequestWithoutErrors(String body) throws Exception {
		String path = taskPath(this.groupA.getId(), 1L);
		this.mockMvc
			.perform(patchJson(path, this.leader, body))
			.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	static Stream<String> invalidUpdateSyntaxPayloads() {
		return Stream.of("[]", "{\"title\": ", "null", """
				{"title": 123}
				""", """
				{"description": 456}
				""", """
				{"dueDate": "2026-02-29"}
				""", """
				{"dueDate": "2026/12/01"}
				""");
	}

	@Test
	void updateTaskNonNumericTaskIdReturns400BadRequest() throws Exception {
		String path = "/api/groups/" + this.groupA.getId() + "/tasks/khong-phai-so";
		this.mockMvc
			.perform(patchJson(path, this.leader, "{\"title\": \"Sửa\"}"))
			.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void updateTaskStaticValidationErrorsForEmptyBodyNullOrBlankFields() throws Exception {
		String path = taskPath(this.groupA.getId(), 999999L);

		// Body rỗng {} trả field: null trước khi kiểm tra 404/403
		this.mockMvc
			.perform(patchJson(path, this.outsider, "{}"))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(), path))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value(nullValue()))
			.andExpect(jsonPath("$.errors[0].message").value("Cần cung cấp ít nhất một trường để cập nhật"));

		this.mockMvc
			.perform(patchJson(path, this.member, """
					{"title": null, "dueDate": null}
					"""))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(), path))
			.andExpect(jsonPath("$.errors", hasSize(2)))
			.andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("title", "dueDate")));

		this.mockMvc
			.perform(patchJson(path, this.leader, """
					{"title": "   "}
					"""))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(), path))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("title"));

		this.mockMvc
			.perform(patchJson(path, this.leader, """
					{"title": "%s"}
					""".formatted("c".repeat(256))))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(), path))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("title"));
	}

	@Test
	void updateTaskNotFoundRunsBefore403EvenForGroupMember() throws Exception {
		Task taskInGroupA = this.taskRepository.save(new Task(this.groupA.getId(), "Nhiệm vụ nhóm A", null,
				LocalDate.now(this.clock).plusDays(2), this.member.getId(), this.leader.getId(),
				Instant.now(this.clock)));
		Task taskInGroupB = this.taskRepository.save(new Task(this.groupB.getId(), "Nhiệm vụ nhóm B", null,
				LocalDate.now(this.clock).plusDays(2), this.otherGroupLeader.getId(), this.otherGroupLeader.getId(),
				Instant.now(this.clock)));

		String validPatch = """
				{"title": "Thử sửa"}
				""";

		// Người ngoài nhóm gọi task tồn tại -> 404
		String pathA = taskPath(this.groupA.getId(), taskInGroupA.getId());
		this.mockMvc
			.perform(patchJson(pathA, this.outsider, validPatch))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", pathA))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// MEMBER gọi task không tồn tại -> 404 (không được trả 403)
		String missingTaskPath = taskPath(this.groupA.getId(), taskInGroupB.getId() + 9999L);
		this.mockMvc
			.perform(patchJson(missingTaskPath, this.member, validPatch))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhiệm vụ", missingTaskPath))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// MEMBER và LEADER của groupA gọi task của groupB qua URL groupA -> 404 (không làm lộ task nhóm khác)
		String crossGroupPath = taskPath(this.groupA.getId(), taskInGroupB.getId());
		this.mockMvc
			.perform(patchJson(crossGroupPath, this.member, validPatch))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhiệm vụ", crossGroupPath))
			.andExpect(jsonPath("$.errors").doesNotExist());

		this.mockMvc
			.perform(patchJson(crossGroupPath, this.leader, validPatch))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhiệm vụ", crossGroupPath))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void updateTaskAsMemberReturns403BeforeBusinessDueDateValidation() throws Exception {
		Task existing = this.taskRepository.save(new Task(this.groupA.getId(), "Nhiệm vụ nhóm A", null,
				LocalDate.now(this.clock).plusDays(2), this.member.getId(), this.leader.getId(),
				Instant.now(this.clock)));

		String path = taskPath(this.groupA.getId(), existing.getId());
		String pastDueDatePatch = """
				{"dueDate": "%s"}
				""".formatted(LocalDate.now(this.clock).minusDays(1));

		this.mockMvc
			.perform(patchJson(path, this.member, pastDueDatePatch))
			.andExpectAll(problem(403, "FORBIDDEN", "Chỉ Trưởng nhóm được thực hiện thao tác này", path))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void updateTaskAsLeaderWithPastDueDateReturns400ValidationErrorWithoutPersisting() throws Exception {
		LocalDate initialDueDate = LocalDate.now(this.clock).plusDays(5);
		Task existing = this.taskRepository.save(new Task(this.groupA.getId(), "Tiêu đề gốc", "Mô tả gốc",
				initialDueDate, this.member.getId(), this.leader.getId(), Instant.now(this.clock)));

		String path = taskPath(this.groupA.getId(), existing.getId());
		String body = """
				{"title": "Không được lưu", "dueDate": "%s"}
				""".formatted(LocalDate.now(this.clock).minusDays(1));

		this.mockMvc
			.perform(patchJson(path, this.leader, body))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(), path))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("dueDate"))
			.andExpect(jsonPath("$.errors[0].message").value("Hạn chót không được ở trong quá khứ"));

		Task unchanged = this.taskRepository.findById(existing.getId()).orElseThrow();
		assertThat(unchanged.getTitle()).isEqualTo("Tiêu đề gốc");
		assertThat(unchanged.getDueDate()).isEqualTo(initialDueDate);
	}

	@Test
	void memberOfGroupACallingGroupBEndpointsWithValidPayloadsReturns404() throws Exception {
		LocalDate validDueDate = LocalDate.now(this.clock).plusDays(3);
		Task taskInGroupB = this.taskRepository.save(new Task(this.groupB.getId(), "Nhiệm vụ nhóm B", null, validDueDate,
				this.otherGroupLeader.getId(), this.otherGroupLeader.getId(), Instant.now(this.clock)));

		String createBody = """
				{"title": "Tạo chéo nhóm", "dueDate": "%s", "assigneeId": %d}
				""".formatted(validDueDate, this.otherGroupLeader.getId());
		this.mockMvc
			.perform(postJson(tasksPath(this.groupB.getId()), this.member, createBody))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", tasksPath(this.groupB.getId())))
			.andExpect(jsonPath("$.errors").doesNotExist());
		assertThat(this.taskRepository.count()).isEqualTo(1L);

		String patchBody = """
				{"title": "Sửa chéo nhóm"}
				""";
		String patchPath = taskPath(this.groupB.getId(), taskInGroupB.getId());
		this.mockMvc
			.perform(patchJson(patchPath, this.member, patchBody))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", patchPath))
			.andExpect(jsonPath("$.errors").doesNotExist());

		String reassignPath = assigneePath(taskInGroupB);
		this.mockMvc
			.perform(patchJson(reassignPath, this.member, assigneeBody(this.leader.getId())))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", reassignPath))
			.andExpect(jsonPath("$.errors").doesNotExist());

		String statusEndpointPath = statusPath(taskInGroupB);
		this.mockMvc
			.perform(patchJson(statusEndpointPath, this.member, statusBody("IN_PROGRESS")))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", statusEndpointPath))
			.andExpect(jsonPath("$.errors").doesNotExist());

		String listGroupBPath = tasksPath(this.groupB.getId());
		this.mockMvc
			.perform(getAs(listGroupBPath, this.member))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", listGroupBPath))
			.andExpect(jsonPath("$.errors").doesNotExist());

		String detailGroupBPath = taskPath(this.groupB.getId(), taskInGroupB.getId());
		this.mockMvc
			.perform(getAs(detailGroupBPath, this.member))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", detailGroupBPath))
			.andExpect(jsonPath("$.errors").doesNotExist());

		Task unchanged = this.taskRepository.findById(taskInGroupB.getId()).orElseThrow();
		assertThat(unchanged.getTitle()).isEqualTo("Nhiệm vụ nhóm B");
		assertThat(unchanged.getAssigneeId()).isEqualTo(this.otherGroupLeader.getId());
		assertThat(unchanged.getStatus()).isEqualTo(TaskStatus.TODO);
		assertThat(unchanged.getUpdatedAt()).isEqualTo(taskInGroupB.getUpdatedAt());
	}

	@Test
	void concurrentPartialUpdatesPreserveBothFieldsWithoutLostUpdate() throws Exception {
		LocalDate initialDueDate = LocalDate.now(this.clock).plusDays(4);
		Task existing = this.taskRepository.save(new Task(this.groupA.getId(), "Tiêu đề gốc", "Mô tả gốc",
				initialDueDate, this.member.getId(), this.leader.getId(), Instant.now(this.clock)));
		String path = taskPath(this.groupA.getId(), existing.getId());

		CountDownLatch tx1Locked = new CountDownLatch(1);
		CountDownLatch tx2Dispatched = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<?> tx1Future = executor.submit(() -> {
				this.transactionTemplate.executeWithoutResult(status -> {
					this.taskService.updateTask(this.groupA.getId(), existing.getId(), this.leader.getId(),
							new UpdateTaskRequest(true, "Tiêu đề mới", false, null, false, null));
					tx1Locked.countDown();
					assertThat(awaitLatch(tx2Dispatched)).isTrue();
					boolean waiterObserved = awaitTaskLockWaiter();
					assertThat(waiterObserved).isTrue();
				});
			});

			Future<?> tx2Future = executor.submit(() -> {
				assertThat(awaitLatch(tx1Locked)).isTrue();
				tx2Dispatched.countDown();
				this.mockMvc
					.perform(patchJson(path, this.leader, """
							{"description": "Mô tả mới"}
							"""))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.title").value("Tiêu đề mới"))
					.andExpect(jsonPath("$.description").value("Mô tả mới"))
					.andExpect(jsonPath("$.dueDate").value(initialDueDate.toString()));
				return null;
			});

			tx1Future.get(10, TimeUnit.SECONDS);
			tx2Future.get(10, TimeUnit.SECONDS);
		}
		finally {
			executor.shutdownNow();
		}

		Task persisted = this.taskRepository.findById(existing.getId()).orElseThrow();
		assertThat(persisted.getTitle()).isEqualTo("Tiêu đề mới");
		assertThat(persisted.getDescription()).isEqualTo("Mô tả mới");
		assertThat(persisted.getDueDate()).isEqualTo(initialDueDate);
	}

	private static boolean awaitLatch(CountDownLatch latch) {
		try {
			return latch.await(5, TimeUnit.SECONDS);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	private boolean awaitTaskLockWaiter() {
		long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (System.nanoTime() < deadlineNanos) {
			Boolean waitingOnTasks = this.jdbcTemplate.queryForObject("""
					SELECT EXISTS (
						SELECT 1
						FROM pg_locks waiting
						JOIN pg_locks rel ON rel.pid = waiting.pid
						WHERE NOT waiting.granted
						  AND rel.relation = 'tasks'::regclass
					)
					""", Boolean.class);
			if (Boolean.TRUE.equals(waitingOnTasks)) {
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

	// ---------------------------------------------------------------- PATCH /api/groups/{groupId}/tasks/{taskId}/assignee

	private Task taskAssignedToMember() {
		return this.taskRepository.save(new Task(this.groupA.getId(), "Phân công", "Nội dung", LocalDate.now(this.clock),
				this.member.getId(), this.leader.getId(), Instant.parse("2026-01-01T00:00:00Z")));
	}

	private String assigneePath(Task task) {
		return taskPath(task.getGroupId(), task.getId()) + "/assignee";
	}

	private static String assigneeBody(Long userId) {
		return "{\"assigneeId\":%d}".formatted(userId);
	}

	@Test
	void reassignTaskFromLeaderToMemberPreservesCreator() throws Exception {
		Task task = this.taskRepository.save(new Task(this.groupA.getId(), "Phân công", null, LocalDate.now(this.clock),
				this.leader.getId(), this.leader.getId(), Instant.parse("2026-01-01T00:00:00Z")));
		String response = this.mockMvc.perform(patchJson(assigneePath(task), this.leader, assigneeBody(this.member.getId())))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.assignee.id").value(this.member.getId()))
			.andExpect(jsonPath("$.assignee.fullName").value(this.member.getFullName()))
			.andExpect(jsonPath("$.creator.id").value(this.leader.getId()))
			.andExpect(jsonPath("$.creator.fullName").value(this.leader.getFullName()))
			.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

		Task saved = this.taskRepository.findById(task.getId()).orElseThrow();
		assertThat(saved.getAssigneeId()).isEqualTo(this.member.getId());
		assertThat(saved.getCreatorId()).isEqualTo(this.leader.getId());
		assertThat(saved.getUpdatedAt()).isAfter(task.getUpdatedAt());
		assertThat(saved.getUpdatedAt()).isEqualTo(Instant.parse(JsonPath.<String>read(response, "$.updatedAt")));
	}

	@Test
	void reassignTaskAfterFormerAssigneeLeftAndRetryPreservesTimestamp() throws Exception {
		Task task = taskAssignedToMember();
		this.groupMemberRepository.delete(this.memberMembershipInGroupA);
		String path = assigneePath(task);
		String body = assigneeBody(this.leader.getId());
		String response = this.mockMvc.perform(patchJson(path, this.leader, body))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(task.getId()))
			.andExpect(jsonPath("$.groupId").value(task.getGroupId()))
			.andExpect(jsonPath("$.title").value(task.getTitle()))
			.andExpect(jsonPath("$.description").value(task.getDescription()))
			.andExpect(jsonPath("$.dueDate").value(task.getDueDate().toString()))
			.andExpect(jsonPath("$.status").value("TODO"))
			.andExpect(jsonPath("$.creator.id").value(this.leader.getId()))
			.andExpect(jsonPath("$.assignee.id").value(this.leader.getId()))
			.andExpect(jsonPath("$.assignee.fullName").value(this.leader.getFullName()))
			.andExpect(jsonPath("$.createdAt").value(task.getCreatedAt().toString()))
			.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		Task saved = this.taskRepository.findById(task.getId()).orElseThrow();
		assertThat(saved.getUpdatedAt()).isAfter(task.getUpdatedAt());
		assertThat(saved.getUpdatedAt()).isEqualTo(Instant.parse(JsonPath.<String>read(response, "$.updatedAt")));
		assertThat(saved.getAssigneeId()).isEqualTo(this.leader.getId());

		this.mockMvc.perform(patchJson(path, this.leader, body))
			.andExpect(status().isOk())
			.andExpect(content().json(response));
		assertThat(this.taskRepository.findById(task.getId()).orElseThrow().getUpdatedAt()).isEqualTo(saved.getUpdatedAt());
	}

	@Test
	void reassignTaskRejectsFormerAssigneeOutsiderAndUnknownUser() throws Exception {
		Task task = taskAssignedToMember();
		this.groupMemberRepository.delete(this.memberMembershipInGroupA);
		String path = assigneePath(task);
		for (Long userId : new Long[] { this.member.getId(), this.otherGroupLeader.getId(), Long.MAX_VALUE }) {
			this.mockMvc.perform(patchJson(path, this.leader, assigneeBody(userId)))
				.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(), path))
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("assigneeId"))
				.andExpect(jsonPath("$.errors[0].message").value("Người phụ trách phải là thành viên của nhóm"));
		}
		Task unchanged = this.taskRepository.findById(task.getId()).orElseThrow();
		assertThat(unchanged.getAssigneeId()).isEqualTo(task.getAssigneeId());
		assertThat(unchanged.getUpdatedAt()).isEqualTo(task.getUpdatedAt());
	}

	@Test
	void reassignTaskChecksAuthenticationGroupTaskThenRole() throws Exception {
		Task task = taskAssignedToMember();
		Task taskInGroupB = this.taskRepository.save(new Task(this.groupB.getId(), "Nhiệm vụ nhóm B", null,
				LocalDate.now(this.clock), this.otherGroupLeader.getId(), this.otherGroupLeader.getId(),
				Instant.parse("2026-01-01T00:00:00Z")));
		String path = assigneePath(task);
		String groupBTaskPath = assigneePath(taskInGroupB);
		String body = assigneeBody(Long.MAX_VALUE);

		this.mockMvc.perform(patch(path).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpectAll(problem(401, "UNAUTHORIZED", CommonErrorCode.UNAUTHORIZED.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());

		for (String groupPath : new String[] { path, taskPath(Long.MAX_VALUE, task.getId()) + "/assignee" }) {
			this.mockMvc.perform(patchJson(groupPath, this.outsider, body))
				.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", groupPath))
				.andExpect(jsonPath("$.errors").doesNotExist());
		}

		// Truy cập chéo groupId với payload hợp lệ: MEMBER nhóm A gọi nhóm B và LEADER nhóm B gọi nhóm A đều nhận 404
		this.mockMvc.perform(patchJson(groupBTaskPath, this.member, assigneeBody(this.leader.getId())))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", groupBTaskPath))
			.andExpect(jsonPath("$.errors").doesNotExist());
		this.mockMvc.perform(patchJson(path, this.otherGroupLeader, assigneeBody(this.leader.getId())))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", path))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// Vai trò gắn theo từng nhóm: MEMBER nhóm A trên nhóm A và LEADER nhóm A nhưng là MEMBER trên nhóm B đều nhận 403
		this.mockMvc.perform(patchJson(path, this.member, body))
			.andExpectAll(problem(403, "FORBIDDEN", "Chỉ Trưởng nhóm được thực hiện thao tác này", path))
			.andExpect(jsonPath("$.errors").doesNotExist());
		this.mockMvc.perform(patchJson(groupBTaskPath, this.leader, assigneeBody(this.leader.getId())))
			.andExpectAll(problem(403, "FORBIDDEN", "Chỉ Trưởng nhóm được thực hiện thao tác này", groupBTaskPath))
			.andExpect(jsonPath("$.errors").doesNotExist());

		for (String missing : new String[] { taskPath(this.groupA.getId(), Long.MAX_VALUE),
				taskPath(this.groupB.getId(), task.getId()) }) {
			String missingPath = missing + "/assignee";
			this.mockMvc.perform(patchJson(missingPath, this.leader, body))
				.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhiệm vụ", missingPath))
				.andExpect(jsonPath("$.errors").doesNotExist());
		}

		// Thành viên đã rời nhóm gọi lại API của nhóm cũ nhận 404 NOT_FOUND
		this.groupMemberRepository.delete(this.memberMembershipInGroupA);
		this.mockMvc.perform(patchJson(path, this.member, assigneeBody(this.leader.getId())))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", path))
			.andExpect(jsonPath("$.errors").doesNotExist());

		Task unchangedA = this.taskRepository.findById(task.getId()).orElseThrow();
		assertThat(unchangedA.getAssigneeId()).isEqualTo(task.getAssigneeId());
		assertThat(unchangedA.getUpdatedAt()).isEqualTo(task.getUpdatedAt());
		Task unchangedB = this.taskRepository.findById(taskInGroupB.getId()).orElseThrow();
		assertThat(unchangedB.getAssigneeId()).isEqualTo(taskInGroupB.getAssigneeId());
		assertThat(unchangedB.getUpdatedAt()).isEqualTo(taskInGroupB.getUpdatedAt());
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"assigneeId\":null}" })
	void reassignTaskRequiresAssigneeBeforeGroupCheck(String body) throws Exception {
		String path = assigneePath(taskAssignedToMember());
		this.mockMvc.perform(patchJson(path, this.outsider, body))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(), path))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("assigneeId"))
			.andExpect(jsonPath("$.errors[0].message").value("Người phụ trách không được để trống"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "{", "{\"assigneeId\":\"2\"}", "{\"assigneeId\":1.5}" })
	void reassignTaskRejectsMalformedBody(String body) throws Exception {
		String path = assigneePath(taskAssignedToMember());
		this.mockMvc.perform(patchJson(path, this.leader, body))
			.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@ParameterizedTest
	@ValueSource(strings = { "/api/groups/x/tasks/1/assignee", "/api/groups/1/tasks/x/assignee" })
	void reassignTaskRejectsInvalidPathIds(String path) throws Exception {
		this.mockMvc.perform(patchJson(path, this.leader, assigneeBody(this.member.getId())))
			.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	// ---------------------------------------------------------------- GET /api/groups/{groupId}/tasks & /{taskId}

	private Task saveTask(WorkGroup group, String title, String description, LocalDate dueDate, TaskStatus status,
			User assignee, User creator, Instant createdAt) {
		Task task = new Task(group.getId(), title, description, dueDate, assignee.getId(), creator.getId(), createdAt);
		ReflectionTestUtils.setField(task, "status", status);
		return this.taskRepository.save(task);
	}

	@Test
	void listTasksReturnsSortedSevenFieldSummariesForLeaderAndMemberAndPreservesFormerAssignee() throws Exception {
		Instant t1 = Instant.parse("2026-11-20T03:00:00Z");
		Instant t2 = Instant.parse("2026-11-21T04:00:00Z");
		Instant t3 = Instant.parse("2026-11-22T05:00:00Z");

		// Cố ý chèn không theo thứ tự dueDate để xác minh sắp xếp dueDate ↑ rồi id ↑
		Task laterSameDateFirst = saveTask(this.groupA, "Nhiệm vụ hạn sau #1", "Mô tả ẩn khỏi danh sách",
				LocalDate.of(2026, 11, 30), TaskStatus.IN_PROGRESS, this.member, this.leader, t1);
		Task laterSameDateSecond = saveTask(this.groupA, "Nhiệm vụ hạn sau #2", null, LocalDate.of(2026, 11, 30),
				TaskStatus.TODO, this.leader, this.leader, t2);
		Task earliest = saveTask(this.groupA, "Nhiệm vụ gấp nhất", "Mô tả gấp", LocalDate.of(2026, 11, 25),
				TaskStatus.DONE, this.member, this.leader, t3);
		// Nhiệm vụ thuộc nhóm khác không được xuất hiện trong danh sách nhóm A
		saveTask(this.groupB, "Nhiệm vụ nhóm B", null, LocalDate.of(2026, 11, 20), TaskStatus.TODO,
				this.otherGroupLeader, this.otherGroupLeader, t1);

		String path = tasksPath(this.groupA.getId());
		for (User actor : new User[] { this.member, this.leader }) {
			this.mockMvc.perform(getAs(path, actor))
				.andExpect(status().isOk())
				.andExpect(content().contentType(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.page").value(0))
				.andExpect(jsonPath("$.size").value(20))
				.andExpect(jsonPath("$.totalItems").value(3))
				.andExpect(jsonPath("$.totalPages").value(1))
				.andExpect(jsonPath("$.items", hasSize(3)))
				.andExpect(jsonPath("$.items[0].id").value(earliest.getId()))
				.andExpect(jsonPath("$.items[0].title").value("Nhiệm vụ gấp nhất"))
				.andExpect(jsonPath("$.items[0].status").value("DONE"))
				.andExpect(jsonPath("$.items[0].dueDate").value("2026-11-25"))
				.andExpect(jsonPath("$.items[0].assignee.id").value(this.member.getId()))
				.andExpect(jsonPath("$.items[0].assignee.fullName").value(this.member.getFullName()))
				.andExpect(jsonPath("$.items[0].creator.id").value(this.leader.getId()))
				.andExpect(jsonPath("$.items[0].creator.fullName").value(this.leader.getFullName()))
				.andExpect(jsonPath("$.items[0].createdAt").value(t3.toString()))
				.andExpect(jsonPath("$.items[0].description").doesNotExist())
				.andExpect(jsonPath("$.items[0].updatedAt").doesNotExist())
				.andExpect(jsonPath("$.items[0].groupId").doesNotExist())
				.andExpect(jsonPath("$.items[1].id").value(laterSameDateFirst.getId()))
				.andExpect(jsonPath("$.items[2].id").value(laterSameDateSecond.getId()));
		}

		// Thành viên cũ bị loại khỏi nhóm: trưởng nhóm vẫn xem được tên người phụ trách cũ, còn người bị loại nhận 404
		this.groupMemberRepository.delete(this.memberMembershipInGroupA);
		this.mockMvc.perform(getAs(path, this.leader))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].assignee.id").value(this.member.getId()))
			.andExpect(jsonPath("$.items[0].assignee.fullName").value(this.member.getFullName()));
		this.mockMvc.perform(getAs(path, this.member))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", path))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void listTasksFiltersByQueryStatusAssigneeCombinesFiltersAndPaginates() throws Exception {
		Instant created = Instant.parse("2026-11-20T08:00:00Z");
		Task t1 = saveTask(this.groupA, "Thiết kế giao diện đăng nhập", null, LocalDate.of(2026, 11, 25),
				TaskStatus.TODO, this.member, this.leader, created);
		Task t2 = saveTask(this.groupA, "Kiểm thử đăng nhập 100%", null, LocalDate.of(2026, 11, 26),
				TaskStatus.IN_PROGRESS, this.member, this.leader, created);
		Task t3 = saveTask(this.groupA, "Thiết kế cơ sở dữ liệu task_1", null, LocalDate.of(2026, 11, 27),
				TaskStatus.IN_PROGRESS, this.leader, this.leader, created);
		Task t4 = saveTask(this.groupA, "Triển khai đăng nhập Google", null, LocalDate.of(2026, 11, 28),
				TaskStatus.DONE, this.member, this.leader, created);
		Task t5 = saveTask(this.groupA, "Viết tài liệu báo cáo", null, LocalDate.of(2026, 11, 29),
				TaskStatus.TODO, this.leader, this.leader, created);

		String path = tasksPath(this.groupA.getId());

		// Tìm theo q không phân biệt hoa thường (gồm dấu tiếng Việt) và bỏ khoảng trắng hai đầu
		this.mockMvc.perform(getAs(path, this.member).param("q", "  ĐĂNG NHẬP  "))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(3))
			.andExpect(jsonPath("$.items[0].id").value(t1.getId()))
			.andExpect(jsonPath("$.items[1].id").value(t2.getId()))
			.andExpect(jsonPath("$.items[2].id").value(t4.getId()));

		// q chỉ có khoảng trắng coi như không lọc
		this.mockMvc.perform(getAs(path, this.member).param("q", "   "))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(5));

		// Ký tự % và _ trong q được thoát và so như ký tự thường
		this.mockMvc.perform(getAs(path, this.member).param("q", "100%"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].id").value(t2.getId()));
		this.mockMvc.perform(getAs(path, this.member).param("q", "task_1"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].id").value(t3.getId()));

		// Lọc theo status (và ?status= rỗng coi như không lọc)
		this.mockMvc.perform(getAs(path, this.member).param("status", "IN_PROGRESS"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(2))
			.andExpect(jsonPath("$.items[0].id").value(t2.getId()))
			.andExpect(jsonPath("$.items[1].id").value(t3.getId()));
		this.mockMvc.perform(getAs(path, this.member).param("status", ""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(5));

		// Lọc theo assigneeId: có kết quả và người không có nhiệm vụ trả danh sách rỗng
		this.mockMvc.perform(getAs(path, this.member).param("assigneeId", this.leader.getId().toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(2))
			.andExpect(jsonPath("$.items[0].id").value(t3.getId()))
			.andExpect(jsonPath("$.items[1].id").value(t5.getId()));
		this.mockMvc.perform(getAs(path, this.member).param("assigneeId", this.outsider.getId().toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(0)))
			.andExpect(jsonPath("$.totalItems").value(0))
			.andExpect(jsonPath("$.totalPages").value(0));

		// Kết hợp đồng thời q + status + assigneeId
		this.mockMvc
			.perform(getAs(path, this.member)
				.param("q", "đăng nhập")
				.param("status", "IN_PROGRESS")
				.param("assigneeId", this.member.getId().toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].id").value(t2.getId()));

		// Phân trang ổn định: 5 nhiệm vụ với size=2 -> 3 trang (2, 2, 1) và trang 3 rỗng
		this.mockMvc.perform(getAs(path, this.member).param("page", "0").param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.page").value(0))
			.andExpect(jsonPath("$.size").value(2))
			.andExpect(jsonPath("$.totalItems").value(5))
			.andExpect(jsonPath("$.totalPages").value(3))
			.andExpect(jsonPath("$.items", hasSize(2)))
			.andExpect(jsonPath("$.items[0].id").value(t1.getId()))
			.andExpect(jsonPath("$.items[1].id").value(t2.getId()));

		this.mockMvc.perform(getAs(path, this.member).param("page", "1").param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.page").value(1))
			.andExpect(jsonPath("$.items", hasSize(2)))
			.andExpect(jsonPath("$.items[0].id").value(t3.getId()))
			.andExpect(jsonPath("$.items[1].id").value(t4.getId()));

		this.mockMvc.perform(getAs(path, this.member).param("page", "2").param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(1)))
			.andExpect(jsonPath("$.items[0].id").value(t5.getId()));

		this.mockMvc.perform(getAs(path, this.member).param("page", "3").param("size", "2"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items", hasSize(0)))
			.andExpect(jsonPath("$.totalItems").value(5))
			.andExpect(jsonPath("$.totalPages").value(3));
	}

	@Test
	void listTasksValidatesAuthenticationQueryParametersAndMembershipOrder() throws Exception {
		String path = tasksPath(this.groupA.getId());

		// 401 khi chưa đăng nhập
		this.mockMvc.perform(get(path))
			.andExpectAll(problem(401, "UNAUTHORIZED", CommonErrorCode.UNAUTHORIZED.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// 400 VALIDATION_ERROR khi page < 0 hoặc size ngoài [1, 100] (chạy trước kiểm tra thành viên nhóm)
		this.mockMvc.perform(getAs(path, this.outsider).param("page", "-1"))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(), path))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("page"));

		for (String badSize : new String[] { "0", "101" }) {
			this.mockMvc.perform(getAs(path, this.outsider).param("size", badSize))
				.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(), path))
				.andExpect(jsonPath("$.errors", hasSize(1)))
				.andExpect(jsonPath("$.errors[0].field").value("size"));
		}

		// 400 BAD_REQUEST khi status sai hoặc page/size/assigneeId/groupId không phải số
		for (String invalidStatus : new String[] { "INVALID", "todo" }) {
			this.mockMvc.perform(getAs(path, this.outsider).param("status", invalidStatus))
				.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(), path))
				.andExpect(jsonPath("$.errors").doesNotExist());
		}
		this.mockMvc.perform(getAs(path, this.member).param("page", "abc"))
			.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());
		this.mockMvc.perform(getAs(path, this.member).param("size", "abc"))
			.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());
		this.mockMvc.perform(getAs(path, this.member).param("assigneeId", "abc"))
			.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());
		this.mockMvc.perform(getAs("/api/groups/x/tasks", this.member))
			.andExpectAll(
					problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(), "/api/groups/x/tasks"))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// 404 khi người ngoài nhóm, nhóm không tồn tại hoặc trưởng nhóm nhóm B gọi sang nhóm A
		for (String blockedPath : new String[] { path, tasksPath(Long.MAX_VALUE) }) {
			this.mockMvc.perform(getAs(blockedPath, this.outsider))
				.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", blockedPath))
				.andExpect(jsonPath("$.errors").doesNotExist());
		}
		this.mockMvc.perform(getAs(path, this.otherGroupLeader))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", path))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void listTasksRejectsNulInQuery() throws Exception {
		String path = tasksPath(this.groupA.getId());
		for (String bad : new String[] { "\0abc", "a\0bc", "abc\0", "\0", " \0 " }) {
			expectInvalidQuery(path, this.member, bad);
		}

		// Lỗi tham số được báo trước khi kiểm tra nhóm và thành viên, nhưng sau khi xác thực
		expectInvalidQuery(path, this.outsider, "a\0b");
		expectInvalidQuery(tasksPath(Long.MAX_VALUE), this.member, "a\0b");
		this.mockMvc.perform(get(path).param("q", "a\0b"))
			.andExpectAll(problem(401, "UNAUTHORIZED", CommonErrorCode.UNAUTHORIZED.defaultMessage(), path));
	}

	@Test
	void listTasksKeepsValidQueryBehaviour() throws Exception {
		Instant created = Instant.parse("2026-11-20T08:00:00Z");
		Task withBackslash = saveTask(this.groupA, "Sửa đường dẫn docs\\api", null, LocalDate.of(2026, 11, 25),
				TaskStatus.TODO, this.member, this.leader, created);
		saveTask(this.groupA, "Sửa đường dẫn docs/api", null, LocalDate.of(2026, 11, 26), TaskStatus.TODO, this.member,
				this.leader, created);
		String path = tasksPath(this.groupA.getId());

		// Ký tự \ trong q được so như ký tự thường
		this.mockMvc.perform(getAs(path, this.member).param("q", "docs\\api"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items[0].id").value(withBackslash.getId()));

		this.mockMvc.perform(getAs(path, this.outsider).param("q", "docs"))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", path));
	}

	private void expectInvalidQuery(String path, User actor, String query) throws Exception {
		this.mockMvc.perform(getAs(path, actor).param("q", query))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(), path))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("q"))
			.andExpect(jsonPath("$.errors[0].message").value("Từ khóa tìm kiếm chứa ký tự không hợp lệ"));
	}

	@Test
	void getTaskDetailReturnsTenFieldsForLeaderAndMemberIncludingNullDescriptionAndFormerAssignee() throws Exception {
		Instant createdAt = Instant.parse("2026-11-26T08:00:00Z");
		Task withDescription = saveTask(this.groupA, "Thiết kế giao diện", "Bản vẽ theo chuẩn Slate.",
				LocalDate.of(2026, 11, 30), TaskStatus.IN_PROGRESS, this.member, this.leader, createdAt);
		Task withoutDescription = saveTask(this.groupA, "Nhiệm vụ không mô tả", null, LocalDate.of(2026, 12, 1),
				TaskStatus.TODO, this.member, this.leader, createdAt);

		String detailPath = taskPath(this.groupA.getId(), withDescription.getId());
		for (User actor : new User[] { this.member, this.leader }) {
			this.mockMvc.perform(getAs(detailPath, actor))
				.andExpect(status().isOk())
				.andExpect(content().contentType(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.id").value(withDescription.getId()))
				.andExpect(jsonPath("$.groupId").value(this.groupA.getId()))
				.andExpect(jsonPath("$.title").value("Thiết kế giao diện"))
				.andExpect(jsonPath("$.description").value("Bản vẽ theo chuẩn Slate."))
				.andExpect(jsonPath("$.status").value("IN_PROGRESS"))
				.andExpect(jsonPath("$.dueDate").value("2026-11-30"))
				.andExpect(jsonPath("$.assignee.id").value(this.member.getId()))
				.andExpect(jsonPath("$.assignee.fullName").value(this.member.getFullName()))
				.andExpect(jsonPath("$.creator.id").value(this.leader.getId()))
				.andExpect(jsonPath("$.creator.fullName").value(this.leader.getFullName()))
				.andExpect(jsonPath("$.createdAt").value(createdAt.toString()))
				.andExpect(jsonPath("$.updatedAt").value(createdAt.toString()));
		}

		// description null vẫn được trả tường minh
		this.mockMvc.perform(getAs(taskPath(this.groupA.getId(), withoutDescription.getId()), this.member))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.description").value(nullValue()));

		// Người phụ trách cũ rời nhóm: trưởng nhóm vẫn xem được thông tin lịch sử, người rời nhóm nhận 404
		this.groupMemberRepository.delete(this.memberMembershipInGroupA);
		this.mockMvc.perform(getAs(detailPath, this.leader))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.assignee.id").value(this.member.getId()))
			.andExpect(jsonPath("$.assignee.fullName").value(this.member.getFullName()));
		this.mockMvc.perform(getAs(detailPath, this.member))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", detailPath))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void getTaskDetailChecksAuthenticationPathIdsMembershipAndTaskExistence() throws Exception {
		Task taskInGroupA = taskAssignedToMember();
		Task taskInGroupB = saveTask(this.groupB, "Nhiệm vụ nhóm B", null, LocalDate.of(2026, 12, 2), TaskStatus.TODO,
				this.otherGroupLeader, this.otherGroupLeader, Instant.parse("2026-11-26T08:00:00Z"));
		String path = taskPath(this.groupA.getId(), taskInGroupA.getId());

		// 401 khi chưa đăng nhập
		this.mockMvc.perform(get(path))
			.andExpectAll(problem(401, "UNAUTHORIZED", CommonErrorCode.UNAUTHORIZED.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// 400 BAD_REQUEST khi groupId hoặc taskId không phải số
		for (String invalidPath : new String[] { "/api/groups/x/tasks/1", "/api/groups/1/tasks/x" }) {
			this.mockMvc.perform(getAs(invalidPath, this.member))
				.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(), invalidPath))
				.andExpect(jsonPath("$.errors").doesNotExist());
		}

		// 404 khi người ngoài nhóm hoặc nhóm không tồn tại
		for (String blockedPath : new String[] { path, taskPath(Long.MAX_VALUE, taskInGroupA.getId()) }) {
			this.mockMvc.perform(getAs(blockedPath, this.outsider))
				.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", blockedPath))
				.andExpect(jsonPath("$.errors").doesNotExist());
		}
		this.mockMvc.perform(getAs(path, this.otherGroupLeader))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", path))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// 404 khi taskId không tồn tại hoặc thuộc nhóm khác
		for (String missingPath : new String[] { taskPath(this.groupA.getId(), Long.MAX_VALUE),
				taskPath(this.groupA.getId(), taskInGroupB.getId()) }) {
			for (User actor : new User[] { this.member, this.leader }) {
				this.mockMvc.perform(getAs(missingPath, actor))
					.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhiệm vụ", missingPath))
					.andExpect(jsonPath("$.errors").doesNotExist());
			}
		}
	}

	private MockHttpServletRequestBuilder getAs(String path, User actor) {
		return get(path).header(AUTHORIZATION, bearer(actor));
	}

	// ---------------------------------------------------------------- PATCH /api/groups/{groupId}/tasks/{taskId}/status

	private String statusPath(Task task) {
		return taskPath(task.getGroupId(), task.getId()) + "/status";
	}

	private static String statusBody(String status) {
		return "{\"status\":\"%s\"}".formatted(status);
	}

	@Test
	void updateTaskStatusAsAssigneeUpdatesStatusAcrossAllTransitionsAndPreservesIdempotency() throws Exception {
		Task task = taskAssignedToMember();
		String path = statusPath(task);

		String inProgressResponse = this.mockMvc
			.perform(patchJson(path, this.member, statusBody("IN_PROGRESS")))
			.andExpect(status().isOk())
			.andExpect(content().contentType(MediaType.APPLICATION_JSON))
			.andExpect(jsonPath("$.id").value(task.getId()))
			.andExpect(jsonPath("$.groupId").value(task.getGroupId()))
			.andExpect(jsonPath("$.title").value(task.getTitle()))
			.andExpect(jsonPath("$.description").value(task.getDescription()))
			.andExpect(jsonPath("$.status").value("IN_PROGRESS"))
			.andExpect(jsonPath("$.dueDate").value(task.getDueDate().toString()))
			.andExpect(jsonPath("$.assignee.id").value(this.member.getId()))
			.andExpect(jsonPath("$.assignee.fullName").value(this.member.getFullName()))
			.andExpect(jsonPath("$.creator.id").value(this.leader.getId()))
			.andExpect(jsonPath("$.creator.fullName").value(this.leader.getFullName()))
			.andExpect(jsonPath("$.createdAt").value(task.getCreatedAt().toString()))
			.andExpect(jsonPath("$.updatedAt").value(matchesPattern(ISO_UTC_TASK_TIMESTAMP)))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		Task afterInProgress = this.taskRepository.findById(task.getId()).orElseThrow();
		assertThat(afterInProgress.getStatus()).isEqualTo(TaskStatus.IN_PROGRESS);
		assertThat(afterInProgress.getUpdatedAt()).isAfter(task.getUpdatedAt());
		assertThat(afterInProgress.getUpdatedAt())
			.isEqualTo(Instant.parse(JsonPath.<String>read(inProgressResponse, "$.updatedAt")));

		// Gửi trạng thái trùng trạng thái hiện tại -> 200 OK, dữ liệu và updatedAt giữ nguyên
		this.mockMvc.perform(patchJson(path, this.member, statusBody("IN_PROGRESS")))
			.andExpect(status().isOk())
			.andExpect(content().json(inProgressResponse));
		assertThat(this.taskRepository.findById(task.getId()).orElseThrow().getUpdatedAt())
			.isEqualTo(afterInProgress.getUpdatedAt());

		// Chuyển tiếp sang DONE rồi chuyển ngược về TODO đều hợp lệ
		this.mockMvc.perform(patchJson(path, this.member, statusBody("DONE")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("DONE"));
		Task afterDone = this.taskRepository.findById(task.getId()).orElseThrow();
		assertThat(afterDone.getStatus()).isEqualTo(TaskStatus.DONE);
		assertThat(afterDone.getUpdatedAt()).isAfter(afterInProgress.getUpdatedAt());

		this.mockMvc.perform(patchJson(path, this.member, statusBody("TODO")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("TODO"));
		Task afterTodo = this.taskRepository.findById(task.getId()).orElseThrow();
		assertThat(afterTodo.getStatus()).isEqualTo(TaskStatus.TODO);
		assertThat(afterTodo.getUpdatedAt()).isAfter(afterDone.getUpdatedAt());
	}

	@Test
	void updateTaskStatusAsLeaderSucceedsAndBlocksRemovedFormerAssigneeWith404() throws Exception {
		Task task = taskAssignedToMember();
		String path = statusPath(task);

		String leaderUpdateResponse = this.mockMvc
			.perform(patchJson(path, this.leader, statusBody("IN_PROGRESS")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("IN_PROGRESS"))
			.andExpect(jsonPath("$.assignee.id").value(this.member.getId()))
			.andExpect(jsonPath("$.assignee.fullName").value(this.member.getFullName()))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		Task afterLeaderUpdate = this.taskRepository.findById(task.getId()).orElseThrow();
		assertThat(afterLeaderUpdate.getStatus()).isEqualTo(TaskStatus.IN_PROGRESS);
		assertThat(afterLeaderUpdate.getUpdatedAt()).isAfter(task.getUpdatedAt());
		assertThat(afterLeaderUpdate.getUpdatedAt())
			.isEqualTo(Instant.parse(JsonPath.<String>read(leaderUpdateResponse, "$.updatedAt")));

		// Loại người phụ trách khỏi nhóm: người phụ trách cũ gọi cập nhật trạng thái nhận 404 NOT_FOUND
		this.groupMemberRepository.delete(this.memberMembershipInGroupA);
		this.mockMvc.perform(patchJson(path, this.member, statusBody("DONE")))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", path))
			.andExpect(jsonPath("$.errors").doesNotExist());
		Task afterRemovedAttempt = this.taskRepository.findById(task.getId()).orElseThrow();
		assertThat(afterRemovedAttempt.getStatus()).isEqualTo(TaskStatus.IN_PROGRESS);
		assertThat(afterRemovedAttempt.getUpdatedAt()).isEqualTo(afterLeaderUpdate.getUpdatedAt());

		// Trưởng nhóm vẫn cập nhật được trạng thái dù người phụ trách cũ đã rời nhóm
		this.mockMvc.perform(patchJson(path, this.leader, statusBody("DONE")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("DONE"))
			.andExpect(jsonPath("$.assignee.id").value(this.member.getId()))
			.andExpect(jsonPath("$.assignee.fullName").value(this.member.getFullName()));
		Task afterFinalLeaderUpdate = this.taskRepository.findById(task.getId()).orElseThrow();
		assertThat(afterFinalLeaderUpdate.getStatus()).isEqualTo(TaskStatus.DONE);
		assertThat(afterFinalLeaderUpdate.getUpdatedAt()).isAfter(afterLeaderUpdate.getUpdatedAt());
	}

	@Test
	void updateTaskStatusChecksAuthenticationGroupTaskAndRoleOrder() throws Exception {
		Task task = taskAssignedToMember();
		User secondMember = this.userRepository.save(new User("Đỗ Minh Khôi", "second-member@example.com", "$2a$10$hash5"));
		this.groupMemberRepository.save(new GroupMember(this.groupA, secondMember, GroupRole.MEMBER));
		Task taskInGroupB = this.taskRepository.save(new Task(this.groupB.getId(), "Nhiệm vụ nhóm B", null,
				LocalDate.now(this.clock), this.otherGroupLeader.getId(), this.otherGroupLeader.getId(),
				Instant.parse("2026-01-01T00:00:00Z")));

		String path = statusPath(task);
		String groupBTaskPath = statusPath(taskInGroupB);
		String body = statusBody("IN_PROGRESS");

		// 401 khi chưa đăng nhập
		this.mockMvc.perform(patch(path).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpectAll(problem(401, "UNAUTHORIZED", CommonErrorCode.UNAUTHORIZED.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// 404 khi người gọi ngoài nhóm hoặc nhóm không tồn tại
		for (String groupPath : new String[] { path, taskPath(Long.MAX_VALUE, task.getId()) + "/status" }) {
			this.mockMvc.perform(patchJson(groupPath, this.outsider, body))
				.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", groupPath))
				.andExpect(jsonPath("$.errors").doesNotExist());
		}

		// 404 khi trưởng nhóm nhóm B gọi sang nhiệm vụ nhóm A
		this.mockMvc.perform(patchJson(path, this.otherGroupLeader, body))
			.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhóm", path))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// 403 khi là MEMBER trong nhóm nhưng không phải người phụ trách (cả ở nhóm A và nhóm B)
		this.mockMvc.perform(patchJson(path, secondMember, body))
			.andExpectAll(problem(403, "FORBIDDEN",
					"Chỉ người phụ trách hoặc Trưởng nhóm được cập nhật trạng thái nhiệm vụ", path))
			.andExpect(jsonPath("$.errors").doesNotExist());
		this.mockMvc.perform(patchJson(groupBTaskPath, this.leader, body))
			.andExpectAll(problem(403, "FORBIDDEN",
					"Chỉ người phụ trách hoặc Trưởng nhóm được cập nhật trạng thái nhiệm vụ", groupBTaskPath))
			.andExpect(jsonPath("$.errors").doesNotExist());

		// 404 khi taskId không tồn tại hoặc thuộc nhóm khác (chạy trước 403 kể cả khi người gọi là MEMBER)
		for (String missing : new String[] { taskPath(this.groupA.getId(), Long.MAX_VALUE) + "/status",
				taskPath(this.groupA.getId(), taskInGroupB.getId()) + "/status" }) {
			this.mockMvc.perform(patchJson(missing, secondMember, body))
				.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhiệm vụ", missing))
				.andExpect(jsonPath("$.errors").doesNotExist());
			this.mockMvc.perform(patchJson(missing, this.leader, body))
				.andExpectAll(problem(404, "NOT_FOUND", "Không tìm thấy nhiệm vụ", missing))
				.andExpect(jsonPath("$.errors").doesNotExist());
		}

		Task unchangedA = this.taskRepository.findById(task.getId()).orElseThrow();
		assertThat(unchangedA.getStatus()).isEqualTo(TaskStatus.TODO);
		assertThat(unchangedA.getUpdatedAt()).isEqualTo(task.getUpdatedAt());
		Task unchangedB = this.taskRepository.findById(taskInGroupB.getId()).orElseThrow();
		assertThat(unchangedB.getStatus()).isEqualTo(TaskStatus.TODO);
		assertThat(unchangedB.getUpdatedAt()).isEqualTo(taskInGroupB.getUpdatedAt());
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"status\":null}", "{\"status\":\"\"}", "{\"status\":\"   \"}",
			"{\"status\":\"INVALID\"}", "{\"status\":\"done\"}" })
	void updateTaskStatusRejectsMissingOrInvalidStatusBeforeGroupCheck(String body) throws Exception {
		String path = statusPath(taskAssignedToMember());
		this.mockMvc.perform(patchJson(path, this.outsider, body))
			.andExpectAll(problem(400, "VALIDATION_ERROR", CommonErrorCode.VALIDATION_ERROR.defaultMessage(), path))
			.andExpect(jsonPath("$.errors", hasSize(1)))
			.andExpect(jsonPath("$.errors[0].field").value("status"))
			.andExpect(jsonPath("$.errors[0].message").isNotEmpty());
	}

	@ParameterizedTest
	@ValueSource(strings = { "{", "{\"status\":123}", "{\"status\":true}", "{\"status\":[]}", "{\"status\":{}}" })
	void updateTaskStatusRejectsMalformedOrNonStringBody(String body) throws Exception {
		String path = statusPath(taskAssignedToMember());
		this.mockMvc.perform(patchJson(path, this.member, body))
			.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@ParameterizedTest
	@ValueSource(strings = { "/api/groups/x/tasks/1/status", "/api/groups/1/tasks/x/status" })
	void updateTaskStatusRejectsInvalidPathIds(String path) throws Exception {
		this.mockMvc.perform(patchJson(path, this.member, statusBody("IN_PROGRESS")))
			.andExpectAll(problem(400, "BAD_REQUEST", CommonErrorCode.BAD_REQUEST.defaultMessage(), path))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	private MockHttpServletRequestBuilder postJson(String path, User actor, String body) {
		return post(path).header(AUTHORIZATION, bearer(actor)).contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private MockHttpServletRequestBuilder patchJson(String path, User actor, String body) {
		return patch(path).header(AUTHORIZATION, bearer(actor)).contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private String bearer(User actor) {
		return "Bearer " + this.jwtTokenService.issueAccessToken(actor).getTokenValue();
	}

	private static String tasksPath(Long groupId) {
		return "/api/groups/" + groupId + "/tasks";
	}

	private static String taskPath(Long groupId, Long taskId) {
		return "/api/groups/" + groupId + "/tasks/" + taskId;
	}

	private static ResultMatcher[] problem(int status, String code, String detail, String instance) {
		return new ResultMatcher[] { status().is(status), content().contentType(MediaType.APPLICATION_PROBLEM_JSON),
				jsonPath("$.type").value("about:blank"),
				jsonPath("$.title").value(HttpStatus.valueOf(status).getReasonPhrase()),
				jsonPath("$.status").value(status), jsonPath("$.detail").value(detail),
				jsonPath("$.instance").value(instance), jsonPath("$.code").value(code),
				jsonPath("$.timestamp").value(matchesPattern(ISO_UTC_SECONDS)) };
	}

}
