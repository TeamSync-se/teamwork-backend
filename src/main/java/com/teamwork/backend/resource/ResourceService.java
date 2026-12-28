package com.teamwork.backend.resource;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.common.search.SearchQuery;
import com.teamwork.backend.resource.dto.ResourceDownloadUrlResponse;
import com.teamwork.backend.resource.dto.ResourceResponse;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ResourceService {

	static final Duration DOWNLOAD_URL_TTL = Duration.ofMinutes(5);

	static final Duration PREVIEW_URL_TTL = Duration.ofMinutes(5);

	private static final Set<String> PREVIEWABLE_TYPES = Set.of("image/png", "image/jpeg", "application/pdf");

	static final String RESOURCE_NOT_FOUND_MESSAGE = "Không tìm thấy tài nguyên";

	/** Mới tải lên đứng trước; {@code id} phân định các tài nguyên cùng thời điểm để trang không bị lặp. */
	private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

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

	/**
	 * Danh sách tài nguyên của nhóm, mới nhất trước.
	 *
	 * @param query chuỗi tìm trong tên tệp, không phân biệt hoa thường; {@code null} hoặc chuỗi trắng thì không lọc
	 */
	@Transactional(readOnly = true)
	public PageResponse<ResourceResponse> list(Long groupId, Long userId, int page, int size, String query) {
		String fileName = SearchQuery.normalize(query);
		this.access.requireMember(groupId, userId);
		Pageable pageable = PageRequest.of(page, size, NEWEST_FIRST);
		if (pageable.getOffset() > Integer.MAX_VALUE) {
			// JPA không nhận vị trí bắt đầu vượt kiểu int. Không nhóm nào có nhiều tài nguyên đến vậy, nên trang
			// này chắc chắn rỗng; chỉ cần đếm tổng số.
			long total = find(groupId, fileName, PageRequest.of(0, size, NEWEST_FIRST)).getTotalElements();
			return PageResponse.of(new PageImpl<Resource>(List.of(), pageable, total), Resource::toResponse);
		}
		return PageResponse.of(find(groupId, fileName, pageable), Resource::toResponse);
	}

	@Transactional(readOnly = true)
	public ResourceResponse get(Long groupId, Long resourceId, Long userId) {
		this.access.requireMember(groupId, userId);
		return findInGroup(resourceId, groupId).toResponse();
	}

	/** Mỗi lần gọi đều kiểm tra lại quyền rồi ký URL mới; không lưu URL đã cấp. */
	@Transactional(readOnly = true)
	public ResourceDownloadUrlResponse createDownloadUrl(Long groupId, Long resourceId, Long userId) {
		this.access.requireMember(groupId, userId);
		Resource resource = findInGroup(resourceId, groupId);
		return this.storage.presignDownload(resource.getStorageKey(), resource.getFileName(), DOWNLOAD_URL_TTL);
	}

	/** Mỗi lần gọi đều kiểm tra lại quyền, sự tồn tại và định dạng rồi ký URL xem trước mới; không lưu URL. */
	@Transactional(readOnly = true)
	public ResourceDownloadUrlResponse createPreviewUrl(Long groupId, Long resourceId, Long userId) {
		this.access.requireMember(groupId, userId);
		Resource resource = findInGroup(resourceId, groupId);
		// Kiểm tra định dạng sau quyền và sự tồn tại để không làm lộ loại tệp của nhóm khác.
		if (!PREVIEWABLE_TYPES.contains(resource.getContentType())) {
			throw new BusinessException(ResourceErrorCode.PREVIEW_NOT_SUPPORTED);
		}
		return this.storage.presignPreview(resource.getStorageKey(), resource.getFileName(), resource.getContentType(),
				PREVIEW_URL_TTL);
	}

	private Page<Resource> find(Long groupId, String fileName, Pageable pageable) {
		return fileName.isEmpty() ? this.resources.findByGroupId(groupId, pageable)
				: this.resources.findByGroupIdAndFileNameContainingIgnoreCase(groupId, fileName, pageable);
	}

	private Resource findInGroup(Long resourceId, Long groupId) {
		return this.resources.findByIdAndGroupId(resourceId, groupId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, RESOURCE_NOT_FOUND_MESSAGE));
	}

}
