package com.teamwork.backend.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.Map;

import com.teamwork.backend.TestcontainersConfiguration;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ResourceControllerTests {

	private static final byte[] BYTES = "Nội dung".getBytes(StandardCharsets.UTF_8);
	private static final String PATH = "/api/groups/{groupId}/resources";

	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired JwtTokenService tokens;
	@Autowired WorkGroupRepository groups;
	@Autowired GroupMemberRepository memberships;
	@Autowired UserRepository users;
	@Autowired ResourceRepository resources;
	@MockitoBean S3Client r2;

	private final Map<String, byte[]> objects = new HashMap<>();
	private WorkGroup group;
	private User leader;
	private User member;

	@BeforeEach
	void setUp() {
		group = groups.save(new WorkGroup("Nhóm #18", null));
		leader = users.save(new User("Trưởng nhóm", "leader18@example.com", "test"));
		member = users.save(new User("Thành viên", "member18@example.com", "test"));
		memberships.save(new GroupMember(group, leader, GroupRole.LEADER));
		memberships.save(new GroupMember(group, member, GroupRole.MEMBER));

		when(r2.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenAnswer(invocation -> {
			PutObjectRequest put = invocation.getArgument(0);
			RequestBody body = invocation.getArgument(1);
			assertThat(put.bucket()).isEqualTo("test-bucket");
			try (var input = body.contentStreamProvider().newStream()) {
				objects.put(put.key(), input.readAllBytes());
			}
			return PutObjectResponse.builder().build();
		});
		when(r2.deleteObject(any(DeleteObjectRequest.class))).thenAnswer(invocation -> {
			DeleteObjectRequest delete = invocation.getArgument(0);
			assertThat(delete.bucket()).isEqualTo("test-bucket");
			objects.remove(delete.key());
			return DeleteObjectResponse.builder().build();
		});
	}

	@AfterEach
	void cleanDatabase() {
		resources.deleteAllInBatch();
		memberships.deleteAllInBatch();
		groups.deleteAllInBatch();
		users.deleteAllInBatch();
	}

	@ParameterizedTest
	@EnumSource(GroupRole.class)
	void uploadsFileAndPersistsMatchingMetadata(GroupRole role) throws Exception {
		User actor = role == GroupRole.LEADER ? leader : member;
		var result = mvc.perform(upload(group.getId(), actor).file(file("C:\\fakepath\\ Báo cáo.PDF  ", BYTES))
					.param("description", "  Báo cáo mới  "))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.fileName").value("Báo cáo.PDF"))
			.andExpect(jsonPath("$.description").value("Báo cáo mới"))
			.andExpect(jsonPath("$.contentType").value("application/pdf"))
			.andExpect(jsonPath("$.sizeBytes").value(BYTES.length))
			.andExpect(jsonPath("$.uploader.id").value(actor.getId()))
			.andExpect(jsonPath("$.uploader.fullName").value(actor.getFullName()))
			.andExpect(jsonPath("$.storageKey").doesNotExist());

		Map<String, Object> row = jdbc.queryForMap("SELECT * FROM resources");
		result.andExpect(jsonPath("$.id").value(row.get("id")))
			.andExpect(jsonPath("$.createdAt").value(((Timestamp) row.get("created_at")).toInstant().toString()));
		assertThat(row).containsEntry("group_id", group.getId()).containsEntry("uploader_id", actor.getId())
			.containsEntry("file_name", "Báo cáo.PDF").containsEntry("description", "Báo cáo mới")
			.containsEntry("content_type", "application/pdf").containsEntry("size_bytes", (long) BYTES.length);
		assertThat(objects).hasSize(1);
		assertThat(objects.get(row.get("storage_key"))).containsExactly(BYTES);
	}

	@ParameterizedTest
	@CsvSource({ "docx, application/vnd.openxmlformats-officedocument.wordprocessingml.document",
			"png, image/png", "jpg, image/jpeg", "JPEG, image/jpeg", "FiG, application/octet-stream", "zip, application/zip" })
	void derivesTypeFromExtensionAndStoresBlankDescriptionAsNull(String extension, String type) throws Exception {
		mvc.perform(upload(group.getId(), member).file(file("/tmp/f." + extension, BYTES)).param("description", "  "))
			.andExpect(status().isCreated()).andExpect(jsonPath("$.fileName").value("f." + extension))
			.andExpect(jsonPath("$.contentType").value(type)).andExpect(jsonPath("$.description").value(nullValue()));
		assertThat(jdbc.queryForMap("SELECT description, content_type FROM resources"))
			.containsEntry("description", null).containsEntry("content_type", type);
	}

	@Test
	void sameNamePreservesBothContents() throws Exception {
		byte[] second = { 42 };
		for (byte[] bytes : new byte[][] { BYTES, second }) {
			mvc.perform(upload(group.getId(), member).file(file("same.pdf", bytes))).andExpect(status().isCreated());
		}
		var keys = jdbc.queryForList("SELECT storage_key FROM resources ORDER BY id", String.class);
		assertThat(keys).hasSize(2).doesNotHaveDuplicates();
		assertThat(objects.get(keys.get(0))).containsExactly(BYTES);
		assertThat(objects.get(keys.get(1))).containsExactly(second);
	}

	@Test
	void validatesFieldsBeforeWritingAnything() throws Exception {
		invalidField(upload(group.getId(), member), "file");
		for (String name : new String[] { " ", "f.exe", "pdf", "x".repeat(252) + ".pdf" }) {
			invalidField(upload(group.getId(), member).file(file(name, BYTES)), "file");
		}
		invalidField(upload(group.getId(), member).file(file("empty.pdf", new byte[0])), "file");
		invalidField(upload(group.getId(), member).file(file("a.pdf", BYTES)).file(file("b.pdf", BYTES)), "file");
		invalidField(upload(group.getId(), member).file(file("a.pdf", BYTES)).param("description", "x".repeat(501)),
				"description");
		problem(upload(group.getId(), member).file(file("large.pdf", new byte[50 * 1024 * 1024 + 1])),
				413, "PAYLOAD_TOO_LARGE");
		verifyNoInteractions(r2);
		assertThat(resources.count()).isZero();
	}

	@Test
	void enforcesMembershipAuthenticationAndRequestFormat() throws Exception {
		WorkGroup other = groups.save(new WorkGroup("Nhóm khác", null));
		User outsider = users.save(new User("Người ngoài", "outside18@example.com", "test"));
		problem(upload(group.getId(), outsider).file(file("a.pdf", BYTES)), 404, "NOT_FOUND");
		problem(upload(other.getId(), member).file(file("a.pdf", BYTES)), 404, "NOT_FOUND");
		problem(upload("abc", member).file(file("a.pdf", BYTES)), 400, "BAD_REQUEST");
		problem(multipart(PATH, group.getId()).file(file("a.pdf", BYTES)), 401, "UNAUTHORIZED");
		problem(post(PATH, group.getId()).header(AUTHORIZATION, bearer(member)).contentType(MediaType.APPLICATION_JSON)
			.content("{}"), 415, "UNSUPPORTED_MEDIA_TYPE");
		verifyNoInteractions(r2);
		assertThat(resources.count()).isZero();
	}

	@Test
	void failedPutKeepsOriginalErrorWhenDeleteAlsoFails() throws Exception {
		doThrow(S3Exception.builder().statusCode(500).message("test").build(),
				SdkClientException.create("test")).when(r2).putObject(any(PutObjectRequest.class), any(RequestBody.class));
		doThrow(SdkClientException.create("Lỗi kết nối khi xóa")).when(r2).deleteObject(any(DeleteObjectRequest.class));
		for (int status : new int[] { 502, 503 }) {
			problem(upload(group.getId(), member).file(file("a.pdf", BYTES)), status, "EXTERNAL_SERVICE_ERROR");
			assertThat(resources.count()).isZero();
		}
	}

	@Test
	void lostPutResponseDeletesStoredObjectAndLeavesDatabaseEmpty() throws Exception {
		doAnswer(invocation -> {
			PutObjectRequest put = invocation.getArgument(0);
			objects.put(put.key(), BYTES);
			throw SdkClientException.create("Hết thời gian chờ phản hồi sau khi R2 đã lưu tệp");
		}).when(r2).putObject(any(PutObjectRequest.class), any(RequestBody.class));

		problem(upload(group.getId(), member).file(file("a.pdf", BYTES)), 503, "EXTERNAL_SERVICE_ERROR");

		assertThat(objects).isEmpty();
		assertThat(resources.count()).isZero();
		verify(r2).deleteObject(any(DeleteObjectRequest.class));
	}

	@Test
	void commitFailureDeletesOnlyTheNewObject() throws Exception {
		// Ràng buộc tạm chỉ báo lỗi ở commit, sau khi Hibernate flush thành công.
		jdbc.execute("ALTER TABLE resources ADD CONSTRAINT test_resource_name UNIQUE (file_name) DEFERRABLE INITIALLY DEFERRED");
		try {
			mvc.perform(upload(group.getId(), member).file(file("same.pdf", BYTES))).andExpect(status().isCreated());
			String original = jdbc.queryForObject("SELECT storage_key FROM resources", String.class);
			problem(upload(group.getId(), member).file(file("same.pdf", new byte[] { 10 })), 500, "INTERNAL_ERROR");
			assertThat(objects).containsOnlyKeys(original);
			assertThat(objects.get(original)).containsExactly(BYTES);
			assertThat(resources.count()).isOne();
		}
		finally {
			jdbc.execute("ALTER TABLE resources DROP CONSTRAINT test_resource_name");
		}
	}

	private MockMultipartHttpServletRequestBuilder upload(Object groupId, User user) {
		return multipart(PATH, groupId).header(AUTHORIZATION, bearer(user));
	}

	private String bearer(User user) {
		return "Bearer " + tokens.issueAccessToken(user).getTokenValue();
	}

	private static MockMultipartFile file(String name, byte[] bytes) {
		return new MockMultipartFile("file", name, "text/plain", bytes);
	}

	private ResultActions problem(RequestBuilder request, int status, String code) throws Exception {
		return mvc.perform(request).andExpect(status().is(status))
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON)).andExpect(jsonPath("$.code").value(code));
	}

	private void invalidField(RequestBuilder request, String field) throws Exception {
		problem(request, 400, "VALIDATION_ERROR").andExpect(jsonPath("$.errors[0].field").value(field))
			.andExpect(jsonPath("$.errors[0].message").isNotEmpty());
	}

}
