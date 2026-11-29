package com.prdmanage.module.inbox;

import com.prdmanage.module.access.ObjectKey;
import java.time.LocalDateTime;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CommentNotifications {
    public static final int MENTION = 1;
    public static final int REPLY = 2;

    private final InboxMapper inbox;

    CommentNotifications(InboxMapper inbox) {
        this.inbox = inbox;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void save(long actorId, ObjectKey target, long commentId, Map<Long, Integer> recipients, LocalDateTime at) {
        recipients.forEach((id, reasons) -> inbox.merge(id, actorId, target, commentId, reasons, at));
    }
}
