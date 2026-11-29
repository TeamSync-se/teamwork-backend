package com.teamwork.backend.common.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.teamwork.backend.TestcontainersConfiguration;
import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.auth.JwtTokenService;
import com.teamwork.backend.group.GroupMember;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.group.WorkGroupRepository;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Kiểm tra quyền theo nhóm (issue #12) đi qua toàn bộ chuỗi xử lý thật: Spring Security, {@link GroupAccessService}
 * và định dạng lỗi chung. Hiện chưa có API thật nào chỉ dành cho Trưởng nhóm, nên test dùng
 * {@link AccessProbeController}, một controller chỉ có trong test, gọi đúng các hàm mà service thật sẽ gọi.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, GroupAccessHttpTests.AccessProbeController.class })
class GroupAccessHttpTests {

	private static final String PROBE_PATH = "/api/groups/{groupId}/access-probe";

	private static final String LEADER_ONLY_PATH = PROBE_PATH + "/leader-only";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JwtTokenService jwtTokenService;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private WorkGroupRepository workGroupRepository;

	@Autowired
	private GroupMemberRepository groupMemberRepository;

	private User leaderA;

	private User memberA;

	private User leaderB;

	private User outsider;

	private long groupA;

	private long groupB;

	@BeforeEach
	void createGroups() {
		deleteAllData();
		this.leaderA = this.userRepository.save(new User("Nguyễn Văn A", "leader-a@example.com", "$2a$10$hash"));
		this.memberA = this.userRepository.save(new User("Trần Thị B", "member-a@example.com", "$2a$10$hash"));
		this.leaderB = this.userRepository.save(new User("Phạm Văn D", "leader-b@example.com", "$2a$10$hash"));
		this.outsider = this.userRepository.save(new User("Lê Văn C", "outsider@example.com", "$2a$10$hash"));

		WorkGroup a = this.workGroupRepository.save(new WorkGroup("Nhóm A", null));
		WorkGroup b = this.workGroupRepository.save(new WorkGroup("Nhóm B", null));
		this.groupMemberRepository.save(new GroupMember(a, this.leaderA, GroupRole.LEADER));
		this.groupMemberRepository.save(new GroupMember(a, this.memberA, GroupRole.MEMBER));
		this.groupMemberRepository.save(new GroupMember(b, this.leaderB, GroupRole.LEADER));
		this.groupA = a.getId();
		this.groupB = b.getId();
	}

	/** Các lớp test khác dùng chung CSDL và xóa bảng {@code users}; dòng thành viên còn lại sẽ chặn việc đó. */
	@AfterEach
	void deleteAllData() {
		this.groupMemberRepository.deleteAllInBatch();
		this.workGroupRepository.deleteAllInBatch();
		this.userRepository.deleteAllInBatch();
	}

	@Test
	void requestWithoutTokenReturns401() throws Exception {
		this.mockMvc.perform(get(PROBE_PATH, this.groupA))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	@Test
	void everyMemberPassesMemberCheckWithOwnRole() throws Exception {
		this.mockMvc.perform(get(PROBE_PATH, this.groupA).header(AUTHORIZATION, bearerTokenOf(this.leaderA)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.role").value("LEADER"));
		this.mockMvc.perform(get(PROBE_PATH, this.groupA).header(AUTHORIZATION, bearerTokenOf(this.memberA)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.role").value("MEMBER"));
	}

	/** Mục 6 của {@code docs/api/conventions.md}: người ngoài nhóm nhận đúng lỗi như khi nhóm không tồn tại. */
	@Test
	void outsiderAndMissingGroupGetSameNotFound() throws Exception {
		String outsiderBody = this.mockMvc
			.perform(get(PROBE_PATH, this.groupA).header(AUTHORIZATION, bearerTokenOf(this.outsider)))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(outsiderBody).doesNotContain("Nhóm A");

		this.mockMvc.perform(get(PROBE_PATH, this.groupB + 1000).header(AUTHORIZATION, bearerTokenOf(this.outsider)))
			.andExpect(status().isNotFound())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.detail").value("Không tìm thấy nhóm"));
	}

	/** Truy cập chéo nhóm: Trưởng nhóm A không đọc hay làm thao tác quản trị được ở nhóm B, và ngược lại. */
	@Test
	void memberOfOneGroupCannotReachAnotherGroup() throws Exception {
		this.mockMvc.perform(get(PROBE_PATH, this.groupB).header(AUTHORIZATION, bearerTokenOf(this.leaderA)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		this.mockMvc.perform(leaderOnly(this.groupB, this.leaderA))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		this.mockMvc.perform(get(PROBE_PATH, this.groupA).header(AUTHORIZATION, bearerTokenOf(this.leaderB)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	/**
	 * Thành viên thường làm thao tác chỉ dành cho Trưởng nhóm nhận 403, kể cả khi body tự xưng là Trưởng nhóm: vai
	 * trò lấy từ CSDL, không lấy từ dữ liệu frontend gửi lên.
	 */
	@Test
	void memberGets403OnLeaderOnlyActionEvenWhenBodyClaimsLeader() throws Exception {
		this.mockMvc.perform(leaderOnly(this.groupA, this.memberA))
			.andExpect(status().isForbidden())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("FORBIDDEN"))
			.andExpect(jsonPath("$.detail").value("Chỉ Trưởng nhóm được thực hiện thao tác này"));

		this.mockMvc.perform(leaderOnly(this.groupA, this.leaderA))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.role").value("LEADER"));
	}

	/** Người ngoài nhóm gọi thao tác của Trưởng nhóm vẫn nhận 404, không nhận 403. */
	@Test
	void outsiderGets404NotForbiddenOnLeaderOnlyAction() throws Exception {
		this.mockMvc.perform(leaderOnly(this.groupA, this.outsider))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	/** Body cố ý có {@code role} và {@code userId} của Trưởng nhóm để thử giả mạo quyền. */
	private MockHttpServletRequestBuilder leaderOnly(long groupId, User caller) {
		return post(LEADER_ONLY_PATH, groupId).header(AUTHORIZATION, bearerTokenOf(caller))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"role\": \"LEADER\", \"userId\": " + this.leaderA.getId() + "}");
	}

	private String bearerTokenOf(User user) {
		return "Bearer " + this.jwtTokenService.issueAccessToken(user).getTokenValue();
	}

	/**
	 * Controller chỉ có trong test, gọi {@link GroupAccessService} đúng cách service thật sẽ gọi. Lớp lồng trong lớp
	 * test nên không bị quét vào ngữ cảnh của các test khác; chỉ có mặt nhờ {@code @Import} ở trên.
	 */
	@RestController
	@RequestMapping(PROBE_PATH)
	static class AccessProbeController {

		private final GroupAccessService groupAccessService;

		AccessProbeController(GroupAccessService groupAccessService) {
			this.groupAccessService = groupAccessService;
		}

		/** Thao tác mọi thành viên đều làm được. */
		@GetMapping
		public Map<String, String> anyMember(@PathVariable Long groupId, @CurrentUserId Long userId) {
			return Map.of("role", this.groupAccessService.requireMember(groupId, userId).role().name());
		}

		/** Thao tác chỉ dành cho Trưởng nhóm. Body bị bỏ qua khi kiểm tra quyền. */
		@PostMapping("/leader-only")
		public Map<String, String> leaderOnly(@PathVariable Long groupId, @CurrentUserId Long userId,
				@RequestBody Map<String, Object> body) {
			return Map.of("role",
					this.groupAccessService.requireRole(groupId, userId, GroupRole.LEADER).role().name());
		}

	}

}
