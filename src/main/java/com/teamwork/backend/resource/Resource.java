package com.teamwork.backend.resource;

import java.time.Instant;

import com.teamwork.backend.resource.dto.ResourceResponse;
import com.teamwork.backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Generated;

@Entity
@Table(name = "resources")
public class Resource {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "group_id", nullable = false)
	private Long groupId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "uploader_id")
	private User uploader;

	@Column(name = "file_name", nullable = false)
	private String fileName;

	@Column(length = 500)
	private String description;

	@Column(name = "content_type", nullable = false, length = 100)
	private String contentType;

	@Column(name = "size_bytes", nullable = false)
	private long sizeBytes;

	@Column(name = "storage_key", nullable = false, unique = true, length = 500)
	private String storageKey;

	@Generated
	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;

	protected Resource() {
	}

	Resource(Long groupId, User uploader, ResourceUpload upload, String storageKey) {
		this.groupId = groupId;
		this.uploader = uploader;
		this.fileName = upload.fileName();
		this.description = upload.description();
		this.contentType = upload.contentType();
		this.sizeBytes = upload.file().getSize();
		this.storageKey = storageKey;
	}

	String getFileName() {
		return this.fileName;
	}

	String getContentType() {
		return this.contentType;
	}

	/** Chỉ dùng trong backend để làm việc với R2; không đưa ra response. */
	String getStorageKey() {
		return this.storageKey;
	}

	ResourceResponse toResponse() {
		return new ResourceResponse(this.id, this.fileName, this.description, this.contentType, this.sizeBytes,
				new ResourceResponse.Uploader(this.uploader.getId(), this.uploader.getFullName()), this.createdAt);
	}

}
