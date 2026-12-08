package com.teamwork.backend.resource;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.resource.dto.ResourceResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/groups/{groupId}/resources")
public class ResourceController {

	private final ResourceService service;

	ResourceController(ResourceService service) {
		this.service = service;
	}

	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ResponseStatus(HttpStatus.CREATED)
	public ResourceResponse upload(@PathVariable Long groupId, @CurrentUserId Long userId,
			@RequestParam MultiValueMap<String, MultipartFile> files,
			@RequestParam(required = false) String description) {
		return this.service.upload(groupId, userId, files, description);
	}

}
