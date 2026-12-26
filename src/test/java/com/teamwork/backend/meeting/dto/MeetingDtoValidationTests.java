package com.teamwork.backend.meeting.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import com.teamwork.backend.meeting.MeetingStatus;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class MeetingDtoValidationTests {

	private static LocalValidatorFactoryBean validator;

	private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

	private static final TimeSlotRequest VALID_SLOT = new TimeSlotRequest(
			OffsetDateTime.parse("2026-11-28T09:00:00+07:00"),
			OffsetDateTime.parse("2026-11-28T10:00:00+07:00"));

	@BeforeAll
	static void initValidator() {
		validator = new LocalValidatorFactoryBean();
		validator.afterPropertiesSet();
	}

	@AfterAll
	static void destroyValidator() {
		validator.close();
	}

	@Test
	void createMeetingRequestTrimsFieldsAndConvertsBlankOptionalFieldsToNull() {
		CreateMeetingRequest request = new CreateMeetingRequest("  Họp sprint 2  ", "   ", "   ", List.of(2L, 3L),
				List.of(VALID_SLOT));

		assertThat(request.title()).isEqualTo("Họp sprint 2");
		assertThat(request.description()).isNull();
		assertThat(request.externalLink()).isNull();
		assertNoViolations(request);
	}

	@Test
	void createMeetingRequestReportsExactFieldPathsForInvalidInputs() {
		CreateMeetingRequest blankTitle = new CreateMeetingRequest("   ", null, null, null, List.of(VALID_SLOT));
		assertSingleViolation(blankTitle, "title", "Tiêu đề cuộc họp không được để trống");

		CreateMeetingRequest longTitle = new CreateMeetingRequest("a".repeat(201), null, null, null,
				List.of(VALID_SLOT));
		assertSingleViolation(longTitle, "title", "Tiêu đề cuộc họp tối đa 200 ký tự");

		CreateMeetingRequest longDescription = new CreateMeetingRequest("Họp", "a".repeat(2001), null, null,
				List.of(VALID_SLOT));
		assertSingleViolation(longDescription, "description", "Mô tả cuộc họp tối đa 2000 ký tự");

		CreateMeetingRequest nullParticipant = new CreateMeetingRequest("Họp", null, null, Arrays.asList(2L, null),
				List.of(VALID_SLOT));
		assertSingleViolation(nullParticipant, "invitedUserIds[1]", "ID thành viên được mời không được để trống");

		CreateMeetingRequest emptySlots = new CreateMeetingRequest("Họp", null, null, null, List.of());
		assertSingleViolation(emptySlots, "timeSlots", "Phải đề xuất ít nhất 1 khung giờ họp");

		List<TimeSlotRequest> twentyOneSlots = IntStream.range(0, 21).mapToObj((i) -> VALID_SLOT).toList();
		CreateMeetingRequest tooManySlots = new CreateMeetingRequest("Họp", null, null, null, twentyOneSlots);
		assertSingleViolation(tooManySlots, "timeSlots", "Tối đa 20 khung giờ đề xuất");

		CreateMeetingRequest nullSlotElement = new CreateMeetingRequest("Họp", null, null, null,
				Arrays.asList((TimeSlotRequest) null));
		assertSingleViolation(nullSlotElement, "timeSlots[0]", "Khung giờ đề xuất không được để trống");

		CreateMeetingRequest missingStartTime = new CreateMeetingRequest("Họp", null, null, null,
				List.of(new TimeSlotRequest(null, OffsetDateTime.parse("2026-11-28T10:00:00Z"))));
		assertSingleViolation(missingStartTime, "timeSlots[0].startTime", "Thời gian bắt đầu không được để trống");

		CreateMeetingRequest missingEndTime = new CreateMeetingRequest("Họp", null, null, null,
				List.of(new TimeSlotRequest(OffsetDateTime.parse("2026-11-28T09:00:00Z"), null)));
		assertSingleViolation(missingEndTime, "timeSlots[0].endTime", "Thời gian kết thúc không được để trống");
	}

	@Test
	void externalLinkValidatorAcceptsValidHttpUrlsAndRejectsInvalidOnesWithSingleMessage() {
		CreateMeetingRequest validHttps = new CreateMeetingRequest("Họp", null, "  https://meet.google.com/abc-xyz  ",
				null, List.of(VALID_SLOT));
		assertThat(validHttps.externalLink()).isEqualTo("https://meet.google.com/abc-xyz");
		assertNoViolations(validHttps);

		CreateMeetingRequest validHttp = new CreateMeetingRequest("Họp", null, "http://localhost:8080/room", null,
				List.of(VALID_SLOT));
		assertNoViolations(validHttp);

		CreateMeetingRequest tooLong = new CreateMeetingRequest("Họp", null, "https://example.com/" + "a".repeat(490),
				null, List.of(VALID_SLOT));
		assertSingleViolation(tooLong, "externalLink", "Liên kết họp trực tuyến tối đa 500 ký tự");

		for (String badUrl : List.of("ftp://example.com", "javascript:alert(1)", "https://", "meet.google.com/abc",
				"https://example.com/room 1", "https://user:pass@meet.google.com/abc")) {
			CreateMeetingRequest invalid = new CreateMeetingRequest("Họp", null, badUrl, null, List.of(VALID_SLOT));
			assertSingleViolation(invalid, "externalLink",
					"Liên kết họp trực tuyến phải là URL bắt đầu bằng http:// hoặc https://");
		}
	}

	@Test
	void jsonSerializationPreservesIsInvitedAndNullFieldsAndRequiresOffsetInTimeSlot() {
		Instant now = Instant.parse("2026-11-26T07:00:00Z");
		MeetingDetailResponse detail = new MeetingDetailResponse(10L, 3L, "Họp", null, null, MeetingStatus.VOTING, null,
				null, null, new MeetingUserSummaryResponse(1L, "Nguyễn Minh Tuấn"), true, 1,
				List.of(new MeetingUserSummaryResponse(1L, "Nguyễn Minh Tuấn")),
				List.of(new TimeSlotResponse(101L, now, now.plusSeconds(3600))), now, now);

		JsonNode detailTree = JSON_MAPPER.readTree(JSON_MAPPER.writeValueAsString(detail));
		assertThat(detailTree.size()).isEqualTo(16);
		assertThat(detailTree.has("isInvited")).isTrue();
		assertThat(detailTree.has("invited")).isFalse();
		assertThat(detailTree.has("confirmedSlotId")).isTrue();
		assertThat(detailTree.get("confirmedSlotId").isNull()).isTrue();

		TimeSlotRequest parsed = JSON_MAPPER.readValue(
				"{\"startTime\":\"2026-11-28T09:00:00+07:00\",\"endTime\":\"2026-11-28T03:00:00Z\"}",
				TimeSlotRequest.class);
		assertThat(parsed.startTime().toInstant()).isEqualTo(Instant.parse("2026-11-28T02:00:00Z"));
		assertThatThrownBy(() -> JSON_MAPPER.readValue(
				"{\"startTime\":\"2026-11-28T09:00:00\",\"endTime\":\"2026-11-28T10:00:00\"}",
				TimeSlotRequest.class))
			.isInstanceOf(RuntimeException.class);
		assertThatThrownBy(() -> JSON_MAPPER.readValue(
				"{\"startTime\":1890000000,\"endTime\":1890003600}", TimeSlotRequest.class))
			.isInstanceOf(RuntimeException.class);
	}

	@Test
	void submitVotesRequestAllowsEmptyListAndRejectsNullListOrNullElements() {
		assertNoViolations(new SubmitVotesRequest(List.of()));
		assertNoViolations(new SubmitVotesRequest(List.of(101L, 102L)));

		assertSingleViolation(new SubmitVotesRequest(null), "selectedSlotIds",
				"Danh sách khung giờ bình chọn không được để trống");
		assertSingleViolation(new SubmitVotesRequest(Arrays.asList(101L, null)), "selectedSlotIds[1]",
				"ID khung giờ bình chọn không được để trống");

		SubmitVotesResponse response = new SubmitVotesResponse(10L, List.of(101L, 102L));
		JsonNode tree = JSON_MAPPER.readTree(JSON_MAPPER.writeValueAsString(response));
		assertThat(tree.size()).isEqualTo(2);
		assertThat(tree.get("meetingId").asLong()).isEqualTo(10L);
		assertThat(tree.get("selectedSlotIds").size()).isEqualTo(2);

		SubmitVotesRequest parsedValid = JSON_MAPPER.readValue("{\"selectedSlotIds\":[101,102]}",
				SubmitVotesRequest.class);
		assertThat(parsedValid.selectedSlotIds()).containsExactly(101L, 102L);

		SubmitVotesRequest parsedWithNull = JSON_MAPPER.readValue("{\"selectedSlotIds\":[101,null]}",
				SubmitVotesRequest.class);
		assertSingleViolation(parsedWithNull, "selectedSlotIds[1]", "ID khung giờ bình chọn không được để trống");

		for (String badJson : List.of("{\"selectedSlotIds\":[\"101\"]}", "{\"selectedSlotIds\":[101.5]}",
				"{\"selectedSlotIds\":[true]}", "{\"selectedSlotIds\":101}")) {
			assertThatThrownBy(() -> JSON_MAPPER.readValue(badJson, SubmitVotesRequest.class))
				.isInstanceOf(RuntimeException.class);
		}
	}

	@Test
	void confirmMeetingRequestDistinguishesNullBlankAndValidExternalLinkAndValidatesFields() {
		ConfirmMeetingRequest omittedLink = new ConfirmMeetingRequest(102L, null);
		assertThat(omittedLink.externalLink()).isNull();
		assertNoViolations(omittedLink);

		ConfirmMeetingRequest emptyLink = new ConfirmMeetingRequest(102L, "");
		assertThat(emptyLink.externalLink()).isEmpty();
		assertNoViolations(emptyLink);

		ConfirmMeetingRequest blankLink = new ConfirmMeetingRequest(102L, "   ");
		assertThat(blankLink.externalLink()).isEmpty();
		assertNoViolations(blankLink);

		ConfirmMeetingRequest trimmedLink = new ConfirmMeetingRequest(102L, "  https://meet.google.com/abc-xyz  ");
		assertThat(trimmedLink.externalLink()).isEqualTo("https://meet.google.com/abc-xyz");
		assertNoViolations(trimmedLink);

		ConfirmMeetingRequest missingSlot = new ConfirmMeetingRequest(null, "https://meet.google.com/abc");
		assertSingleViolation(missingSlot, "confirmedSlotId", "Khung giờ chính thức không được để trống");

		ConfirmMeetingRequest tooLongLink = new ConfirmMeetingRequest(102L,
				"https://example.com/" + "a".repeat(490));
		assertSingleViolation(tooLongLink, "externalLink", "Liên kết họp trực tuyến tối đa 500 ký tự");

		for (String badUrl : List.of("ftp://example.com", "javascript:alert(1)", "https://", "meet.google.com/abc",
				"https://example.com/room 1", "https://user:pass@meet.google.com/abc")) {
			ConfirmMeetingRequest invalidLink = new ConfirmMeetingRequest(102L, badUrl);
			assertSingleViolation(invalidLink, "externalLink",
					"Liên kết họp trực tuyến phải là URL bắt đầu bằng http:// hoặc https://");
		}
	}

	@Test
	void confirmMeetingRequestJsonDeserializationRequiresStrictTypes() {
		ConfirmMeetingRequest withoutLink = JSON_MAPPER.readValue("{\"confirmedSlotId\":102}",
				ConfirmMeetingRequest.class);
		assertThat(withoutLink.confirmedSlotId()).isEqualTo(102L);
		assertThat(withoutLink.externalLink()).isNull();

		ConfirmMeetingRequest withNullLink = JSON_MAPPER.readValue(
				"{\"confirmedSlotId\":102,\"externalLink\":null}", ConfirmMeetingRequest.class);
		assertThat(withNullLink.externalLink()).isNull();

		ConfirmMeetingRequest withBlankLink = JSON_MAPPER.readValue(
				"{\"confirmedSlotId\":102,\"externalLink\":\"   \"}", ConfirmMeetingRequest.class);
		assertThat(withBlankLink.externalLink()).isEmpty();

		ConfirmMeetingRequest withValidLink = JSON_MAPPER.readValue(
				"{\"confirmedSlotId\":102,\"externalLink\":\"  https://meet.google.com/abc  \"}",
				ConfirmMeetingRequest.class);
		assertThat(withValidLink.externalLink()).isEqualTo("https://meet.google.com/abc");

		for (String badJson : List.of("{\"confirmedSlotId\":\"102\"}", "{\"confirmedSlotId\":102.5}",
				"{\"confirmedSlotId\":true}", "{\"confirmedSlotId\":[102]}",
				"{\"confirmedSlotId\":102,\"externalLink\":123}",
				"{\"confirmedSlotId\":102,\"externalLink\":true}",
				"{\"confirmedSlotId\":102,\"externalLink\":[]}",
				"{\"confirmedSlotId\":102,\"externalLink\":{}}")) {
			assertThatThrownBy(() -> JSON_MAPPER.readValue(badJson, ConfirmMeetingRequest.class))
				.isInstanceOf(RuntimeException.class);
		}
	}

	@Test
	void checkMeetingConflictsRequestValidatesFieldsAndStrictJsonTypes() {
		assertNoViolations(new CheckMeetingConflictsRequest(null, List.of(VALID_SLOT)));
		assertNoViolations(new CheckMeetingConflictsRequest(List.of(), List.of(VALID_SLOT)));
		assertNoViolations(new CheckMeetingConflictsRequest(List.of(2L, 3L), List.of(VALID_SLOT)));
		List<TimeSlotRequest> twentySlots = IntStream.range(0, 20).mapToObj((i) -> VALID_SLOT).toList();
		assertNoViolations(new CheckMeetingConflictsRequest(List.of(2L), twentySlots));

		assertSingleViolation(new CheckMeetingConflictsRequest(Arrays.asList(2L, null), List.of(VALID_SLOT)),
				"invitedUserIds[1]", "ID thành viên được mời không được để trống");
		assertSingleViolation(new CheckMeetingConflictsRequest(null, null),
				"timeSlots", "Phải cung cấp ít nhất 1 khung giờ cần kiểm tra");
		assertSingleViolation(new CheckMeetingConflictsRequest(null, List.of()),
				"timeSlots", "Phải cung cấp ít nhất 1 khung giờ cần kiểm tra");
		List<TimeSlotRequest> twentyOneSlots = IntStream.range(0, 21).mapToObj((i) -> VALID_SLOT).toList();
		assertSingleViolation(new CheckMeetingConflictsRequest(null, twentyOneSlots),
				"timeSlots", "Tối đa 20 khung giờ cần kiểm tra");
		assertSingleViolation(new CheckMeetingConflictsRequest(null, Arrays.asList((TimeSlotRequest) null)),
				"timeSlots[0]", "Khung giờ cần kiểm tra không được để trống");
		assertSingleViolation(
				new CheckMeetingConflictsRequest(null,
						List.of(new TimeSlotRequest(null, OffsetDateTime.parse("2026-11-28T10:00:00Z")))),
				"timeSlots[0].startTime", "Thời gian bắt đầu không được để trống");
		assertSingleViolation(
				new CheckMeetingConflictsRequest(null,
						List.of(new TimeSlotRequest(OffsetDateTime.parse("2026-11-28T09:00:00Z"), null))),
				"timeSlots[0].endTime", "Thời gian kết thúc không được để trống");

		CheckMeetingConflictsRequest parsedValid = JSON_MAPPER.readValue("""
				{
				  "invitedUserIds": [2, 3],
				  "timeSlots": [
				    { "startTime": "2026-11-28T09:00:00+07:00", "endTime": "2026-11-28T10:00:00+07:00" }
				  ]
				}
				""", CheckMeetingConflictsRequest.class);
		assertThat(parsedValid.invitedUserIds()).containsExactly(2L, 3L);
		assertThat(parsedValid.timeSlots()).hasSize(1);
		assertNoViolations(parsedValid);

		CheckMeetingConflictsRequest parsedWithNullId = JSON_MAPPER.readValue("""
				{
				  "invitedUserIds": [2, null],
				  "timeSlots": [
				    { "startTime": "2026-11-28T09:00:00Z", "endTime": "2026-11-28T10:00:00Z" }
				  ]
				}
				""", CheckMeetingConflictsRequest.class);
		assertSingleViolation(parsedWithNullId, "invitedUserIds[1]", "ID thành viên được mời không được để trống");

		for (String badJson : List.of(
				"{\"invitedUserIds\":[\"2\"],\"timeSlots\":[{\"startTime\":\"2026-11-28T09:00:00Z\",\"endTime\":\"2026-11-28T10:00:00Z\"}]}",
				"{\"invitedUserIds\":[2.5],\"timeSlots\":[{\"startTime\":\"2026-11-28T09:00:00Z\",\"endTime\":\"2026-11-28T10:00:00Z\"}]}",
				"{\"invitedUserIds\":2,\"timeSlots\":[{\"startTime\":\"2026-11-28T09:00:00Z\",\"endTime\":\"2026-11-28T10:00:00Z\"}]}",
				"{\"invitedUserIds\":[\"abc\"],\"timeSlots\":[{\"startTime\":\"2026-11-28T09:00:00Z\",\"endTime\":\"2026-11-28T10:00:00Z\"}]}",
				"{\"timeSlots\":[{\"startTime\":\"2026-11-28T09:00:00\",\"endTime\":\"2026-11-28T10:00:00\"}]}",
				"{\"timeSlots\":[{\"startTime\":1890000000,\"endTime\":1890003600}]}")) {
			assertThatThrownBy(() -> JSON_MAPPER.readValue(badJson, CheckMeetingConflictsRequest.class))
				.isInstanceOf(RuntimeException.class);
		}
	}

	@Test
	void conflictResponsesSerializeExactFieldNames() {
		MeetingConflictItemResponse item = new MeetingConflictItemResponse(
				new MeetingUserSummaryResponse(2L, "Lê Hoàng An"), 8L, "Họp phân chia nhiệm vụ",
				Instant.parse("2026-11-28T02:30:00Z"), Instant.parse("2026-11-28T04:00:00Z"));
		MeetingConflictCheckResponse checkResponse = new MeetingConflictCheckResponse(true,
				List.of(new MeetingConflictCheckSlotResponse(0, Instant.parse("2026-11-28T02:00:00Z"),
						Instant.parse("2026-11-28T03:00:00Z"), true, List.of(item))));
		JsonNode checkTree = JSON_MAPPER.readTree(JSON_MAPPER.writeValueAsString(checkResponse));
		assertThat(checkTree.size()).isEqualTo(2);
		assertThat(checkTree.get("hasConflicts").asBoolean()).isTrue();
		JsonNode checkSlot = checkTree.get("timeSlots").get(0);
		assertThat(checkSlot.size()).isEqualTo(5);
		assertThat(checkSlot.get("slotIndex").asInt()).isZero();
		assertThat(checkSlot.get("hasConflict").asBoolean()).isTrue();
		JsonNode checkItem = checkSlot.get("conflicts").get(0);
		assertThat(checkItem.size()).isEqualTo(5);
		assertThat(checkItem.get("user").get("id").asLong()).isEqualTo(2L);
		assertThat(checkItem.get("user").get("fullName").asString()).isEqualTo("Lê Hoàng An");
		assertThat(checkItem.get("conflictingMeetingId").asLong()).isEqualTo(8L);
		assertThat(checkItem.get("conflictingMeetingTitle").asString()).isEqualTo("Họp phân chia nhiệm vụ");
		assertThat(checkItem.get("confirmedStartTime").asString()).isEqualTo("2026-11-28T02:30:00Z");
		assertThat(checkItem.get("confirmedEndTime").asString()).isEqualTo("2026-11-28T04:00:00Z");

		MeetingConflictsResponse existingResponse = new MeetingConflictsResponse(10L, MeetingStatus.VOTING, true,
				List.of(new MeetingConflictSlotResponse(101L, Instant.parse("2026-11-28T02:00:00Z"),
						Instant.parse("2026-11-28T03:00:00Z"), true, List.of(item))));
		JsonNode existingTree = JSON_MAPPER.readTree(JSON_MAPPER.writeValueAsString(existingResponse));
		assertThat(existingTree.size()).isEqualTo(4);
		assertThat(existingTree.get("meetingId").asLong()).isEqualTo(10L);
		assertThat(existingTree.get("status").asString()).isEqualTo("VOTING");
		assertThat(existingTree.get("hasConflicts").asBoolean()).isTrue();
		JsonNode existingSlot = existingTree.get("timeSlots").get(0);
		assertThat(existingSlot.size()).isEqualTo(5);
		assertThat(existingSlot.get("slotId").asLong()).isEqualTo(101L);
		assertThat(existingSlot.get("hasConflict").asBoolean()).isTrue();
		assertThat(existingSlot.get("conflicts").size()).isEqualTo(1);
	}

	private static <T> void assertNoViolations(T target) {
		BeanPropertyBindingResult errors = new BeanPropertyBindingResult(target, target.getClass().getSimpleName());
		validator.validate(target, errors);
		assertThat(errors.getAllErrors()).isEmpty();
	}

	private static <T> void assertSingleViolation(T target, String expectedField, String expectedMessage) {
		BeanPropertyBindingResult errors = new BeanPropertyBindingResult(target, target.getClass().getSimpleName());
		validator.validate(target, errors);
		assertThat(errors.getAllErrors()).hasSize(1);
		assertThat(errors.getFieldErrors()).hasSize(1);
		FieldError fieldError = errors.getFieldErrors().getFirst();
		assertThat(fieldError.getField()).isEqualTo(expectedField);
		assertThat(fieldError.getDefaultMessage()).isEqualTo(expectedMessage);
	}

}
