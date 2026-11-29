package com.prdmanage.module.inbox;

import com.prdmanage.module.access.TargetType;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

final class InboxTypes {
    private InboxTypes() {
    }

    enum Reason { MENTION, REPLY }

    record Message(long id, long actorId, String actorName, List<Reason> reasons, TargetType targetType,
                   long targetId, long commentId, LocalDateTime createTime, LocalDateTime readAt) {
    }

    record UnreadCount(int count) {
    }

    record Row(long id, long actorId, String actorName, int reasonMask, TargetType targetType, long targetId,
               long commentId, LocalDateTime createTime, LocalDateTime readAt) {
        Message asMessage() {
            List<Reason> reasons = new ArrayList<>(2);
            if ((reasonMask & CommentNotifications.MENTION) != 0) {
                reasons.add(Reason.MENTION);
            }
            if ((reasonMask & CommentNotifications.REPLY) != 0) {
                reasons.add(Reason.REPLY);
            }
            return new Message(id, actorId, actorName, List.copyOf(reasons), targetType, targetId, commentId,
                    createTime, readAt);
        }
    }
}
