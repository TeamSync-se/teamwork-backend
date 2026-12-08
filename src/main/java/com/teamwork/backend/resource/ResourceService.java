package com.teamwork.backend.resource;

import java.util.UUID;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.resource.dto.ResourceResponse;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ResourceService {

	private final GroupAccessService access;
	private final ResourceRepository resources;
	private final UserRepository users;
	private final ResourceStorage storage;
	private final TransactionTemplate metadataTransaction;

	ResourceService(GroupAccessService access, ResourceRepository resources, UserRepository users,
			ResourceStorage storage, PlatformTransactionManager transactions) {
		this.access = access;
		this.resources = resources;
		this.users = users;
		this.storage = storage;
		this.metadataTransaction = new TransactionTemplate(transactions);
		this.metadataTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	public ResourceResponse upload(Long groupId, Long userId, MultiValueMap<String, MultipartFile> files,
			String description) {
		this.access.requireMember(groupId, userId);
		ResourceUpload upload = ResourceUpload.validate(files, description);
		String key = UUID.randomUUID().toString();
		try {
			this.storage.put(key, upload);
			// Chỉ mở giao dịch sau khi R2 đã nhận tệp. execute trả về sau khi commit.
			return this.metadataTransaction.execute(status -> {
				this.access.requireMember(groupId, userId);
				User uploader = this.users.getReferenceById(userId);
				return this.resources.saveAndFlush(new Resource(groupId, uploader, upload, key)).toResponse();
			});
		}
		catch (RuntimeException failure) {
			try {
				// R2 có thể đã lưu tệp dù phản hồi PUT bị mất.
				this.storage.delete(key);
			}
			catch (RuntimeException cleanupFailure) {
				failure.addSuppressed(cleanupFailure);
			}
			throw failure;
		}
	}

}
