package com.teamwork.backend.thread;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.resource.ResourceRepository;
import com.teamwork.backend.task.TaskRepository;
import com.teamwork.backend.thread.dto.SendThreadMessageRequest;
import com.teamwork.backend.thread.dto.ThreadMessageResponse;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ThreadMessageService {

	/** Phản hồi mới hơn đứng trước; {@code id} phân định các phản hồi cùng thời điểm để phân trang ổn định. */
	private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

	private final GroupAccessService access;
	private final ThreadMessageRepository threadMessages;
	private final ResourceRepository resources;
	private final TaskRepository tasks;
	private final UserRepository users;
	private final ApplicationEventPublisher events;

	ThreadMessageService(GroupAccessService access, ThreadMessageRepository threadMessages,
			ResourceRepository resources, TaskRepository tasks, UserRepository users,
			ApplicationEventPublisher events) {
		this.access = access;
		this.threadMessages = threadMessages;
		this.resources = resources;
		this.tasks = tasks;
		this.users = users;
		this.events = events;
	}

	/**
	 * Lưu phản hồi mới vào đúng thread của tài nguyên hoặc nhiệm vụ thuộc nhóm rồi phát
	 * {@link ThreadMessageSentEvent}; việc đẩy khung STOMP do {@link ThreadMessageBroadcastListener} thực hiện
	 * sau khi giao dịch commit.
	 */
	@Transactional
	public ThreadMessageResponse send(Long groupId, Long userId, SendThreadMessageRequest request) {
		this.access.requireMember(groupId, userId);
		requireTargetInGroup(groupId, request.targetType(), request.targetId());
		User sender = this.users.getReferenceById(userId);
		ThreadMessageResponse response = this.threadMessages
			.saveAndFlush(new ThreadMessage(groupId, request.targetType(), request.targetId(), sender,
					request.content()))
			.toResponse();
		this.events.publishEvent(new ThreadMessageSentEvent(response));
		return response;
	}

	@Transactional(readOnly = true)
	public PageResponse<ThreadMessageResponse> list(Long groupId, Long userId, ThreadTargetType targetType,
			Long targetId, int page, int size) {
		this.access.requireMember(groupId, userId);
		requireTargetInGroup(groupId, targetType, targetId);
		Pageable pageable = PageRequest.of(page, size, NEWEST_FIRST);
		if (pageable.getOffset() > Integer.MAX_VALUE) {
			// JPA không nhận vị trí bắt đầu vượt kiểu int; trả trang rỗng nhưng vẫn giữ đúng totalItems.
			long total = this.threadMessages
				.findByGroupIdAndTargetTypeAndTargetId(groupId, targetType, targetId,
						PageRequest.of(0, size, NEWEST_FIRST))
				.getTotalElements();
			return PageResponse.of(new PageImpl<ThreadMessage>(List.of(), pageable, total), ThreadMessage::toResponse);
		}
		return PageResponse.of(
				this.threadMessages.findByGroupIdAndTargetTypeAndTargetId(groupId, targetType, targetId, pageable),
				ThreadMessage::toResponse);
	}

	/**
	 * Lấy tối đa {@code limit} phản hồi gần nhất của một thread có {@code createdAt} nằm trong {@code [from, to]}
	 * (bao cả hai đầu; {@code null} nghĩa là không giới hạn đầu đó), trả về theo thứ tự cũ → mới
	 * ({@code createdAt ASC, id ASC}). Caller (#25) tự kiểm tra {@code limit} trong khoảng 1..100.
	 */
	@Transactional(readOnly = true)
	public List<ThreadMessageResponse> findRecent(Long groupId, Long userId, ThreadTargetType targetType,
			Long targetId, Instant from, Instant to, int limit) {
		this.access.requireMember(groupId, userId);
		requireTargetInGroup(groupId, targetType, targetId);
		Pageable pageable = PageRequest.of(0, limit, NEWEST_FIRST);
		List<ThreadMessage> desc;
		if (from != null && to != null) {
			desc = this.threadMessages.findByGroupIdAndTargetTypeAndTargetIdAndCreatedAtBetween(groupId, targetType,
					targetId, from, to, pageable);
		}
		else if (from != null) {
			desc = this.threadMessages.findByGroupIdAndTargetTypeAndTargetIdAndCreatedAtGreaterThanEqual(groupId,
					targetType, targetId, from, pageable);
		}
		else if (to != null) {
			desc = this.threadMessages.findByGroupIdAndTargetTypeAndTargetIdAndCreatedAtLessThanEqual(groupId,
					targetType, targetId, to, pageable);
		}
		else {
			desc = this.threadMessages
				.findByGroupIdAndTargetTypeAndTargetId(groupId, targetType, targetId, pageable)
				.getContent();
		}
		List<ThreadMessageResponse> result = new ArrayList<>(desc.size());
		for (int i = desc.size() - 1; i >= 0; i--) {
			result.add(desc.get(i).toResponse());
		}
		return List.copyOf(result);
	}

	private void requireTargetInGroup(Long groupId, ThreadTargetType targetType, Long targetId) {
		switch (targetType) {
			case RESOURCE -> this.resources.findByIdAndGroupId(targetId, groupId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy tài nguyên"));
			case TASK -> this.tasks.findByIdAndGroupId(targetId, groupId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhiệm vụ"));
		}
	}

}
