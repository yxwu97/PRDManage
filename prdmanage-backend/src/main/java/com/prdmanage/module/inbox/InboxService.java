package com.prdmanage.module.inbox;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.inbox.InboxTypes.Message;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class InboxService {
    private final InboxMapper inbox;
    private final BusinessClock clock;

    InboxService(InboxMapper inbox, BusinessClock clock) {
        this.inbox = inbox;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResult<Message> list(long recipient, boolean unread, int pageNum, int pageSize) {
        if (pageNum < 1 || !List.of(10, 20, 50, 100).contains(pageSize)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "收件箱分页参数无效");
        }
        var items = inbox.list(recipient, unread, (pageNum - 1L) * pageSize, pageSize).stream()
                .map(InboxTypes.Row::asMessage).toList();
        return new PageResult<>(items, inbox.count(recipient, unread), pageNum, pageSize);
    }

    public InboxTypes.UnreadCount unreadCount(long recipient) {
        return new InboxTypes.UnreadCount(inbox.count(recipient, true));
    }

    @Transactional
    public Message read(long recipient, long id) {
        inbox.markRead(recipient, id, clock.utcDateTime());
        return inbox.detail(recipient, id).map(InboxTypes.Row::asMessage)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "消息不可访问"));
    }
}
