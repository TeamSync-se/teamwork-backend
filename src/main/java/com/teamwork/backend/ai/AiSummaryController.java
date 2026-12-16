package com.teamwork.backend.ai;

import com.teamwork.backend.ai.dto.AiSummaryRequest;
import com.teamwork.backend.ai.dto.AiSummaryResponse;
import com.teamwork.backend.auth.CurrentUserId;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** API AI tóm tắt trao đổi của nhóm (#25), hợp đồng ở {@code docs/api/ai.md}. */
@RestController
@RequestMapping("/api/groups/{groupId}/ai/summaries")
public class AiSummaryController {

	private final AiSummaryService service;

	AiSummaryController(AiSummaryService service) {
		this.service = service;
	}

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	public AiSummaryResponse summarize(@PathVariable Long groupId, @CurrentUserId Long userId,
			@Valid @RequestBody AiSummaryRequest request) {
		return this.service.summarize(groupId, userId, request);
	}

}
