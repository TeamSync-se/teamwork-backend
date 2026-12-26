package com.teamwork.backend.message;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.common.search.SearchQuery;
import com.teamwork.backend.message.dto.MessageResponse;
import com.teamwork.backend.message.dto.SendMessageRequest;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MessageService {

	/** Tin nhắn mới hơn đứng trước; {@code id} phân định các tin cùng thời điểm để phân trang ổn định. */
	private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

	private final GroupAccessService access;
	private final MessageRepository messages;
	private final UserRepository users;
	private final ApplicationEventPublisher events;

	MessageService(GroupAccessService access, MessageRepository messages, UserRepository users,
			ApplicationEventPublisher events) {
		this.access = access;
		this.messages = messages;
		this.users = users;
		this.events = events;
	}

	/**
	 * Lưu tin nhắn mới rồi phát {@link MessageSentEvent}; việc đẩy khung STOMP do {@link MessageBroadcastListener}
	 * thực hiện sau khi giao dịch commit.
	 */
	@Transactional
	public MessageResponse send(Long groupId, Long userId, SendMessageRequest request) {
		this.access.requireMember(groupId, userId);
		User sender = this.users.getReferenceById(userId);
		MessageResponse response = this.messages.saveAndFlush(new Message(groupId, sender, request.content()))
			.toResponse();
		this.events.publishEvent(new MessageSentEvent(response));
		return response;
	}

	@Transactional(readOnly = true)
	public PageResponse<MessageResponse> list(Long groupId, Long userId, int page, int size, String query) {
		String content = SearchQuery.normalize(query);
		this.access.requireMember(groupId, userId);
		Pageable pageable = PageRequest.of(page, size, NEWEST_FIRST);
		if (pageable.getOffset() > Integer.MAX_VALUE) {
			// JPA không nhận vị trí bắt đầu vượt kiểu int; trả trang rỗng nhưng vẫn giữ đúng totalItems.
			long total = find(groupId, content, PageRequest.of(0, size, NEWEST_FIRST)).getTotalElements();
			return PageResponse.of(new PageImpl<Message>(List.of(), pageable, total), Message::toResponse);
		}
		return PageResponse.of(find(groupId, content, pageable), Message::toResponse);
	}

	private Page<Message> find(Long groupId, String content, Pageable pageable) {
		return content.isEmpty() ? this.messages.findByGroupId(groupId, pageable)
				: this.messages.findByGroupIdAndContentContainingIgnoreCase(groupId, content, pageable);
	}

	/**
	 * Lấy tối đa {@code limit} tin nhắn gần nhất của nhóm có {@code createdAt} nằm trong {@code [from, to]}
	 * (bao cả hai đầu; {@code null} nghĩa là không giới hạn đầu đó), trả về theo thứ tự cũ → mới
	 * ({@code createdAt ASC, id ASC}). Caller (#25) tự kiểm tra {@code limit} trong khoảng 1..100.
	 */
	@Transactional(readOnly = true)
	public List<MessageResponse> findRecent(Long groupId, Long userId, Instant from, Instant to, int limit) {
		this.access.requireMember(groupId, userId);
		Pageable pageable = PageRequest.of(0, limit, NEWEST_FIRST);
		List<Message> desc;
		if (from != null && to != null) {
			desc = this.messages.findByGroupIdAndCreatedAtBetween(groupId, from, to, pageable);
		}
		else if (from != null) {
			desc = this.messages.findByGroupIdAndCreatedAtGreaterThanEqual(groupId, from, pageable);
		}
		else if (to != null) {
			desc = this.messages.findByGroupIdAndCreatedAtLessThanEqual(groupId, to, pageable);
		}
		else {
			desc = this.messages.findByGroupId(groupId, pageable).getContent();
		}
		List<MessageResponse> result = new ArrayList<>(desc.size());
		for (int i = desc.size() - 1; i >= 0; i--) {
			result.add(desc.get(i).toResponse());
		}
		return List.copyOf(result);
	}

}
