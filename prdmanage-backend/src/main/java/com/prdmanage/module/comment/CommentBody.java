package com.prdmanage.module.comment;

import com.prdmanage.module.comment.CommentTypes.RenderedSegment;
import com.prdmanage.module.comment.CommentTypes.Segment;
import com.prdmanage.module.inbox.CommentNotifications;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

@Component
class CommentBody {
    private static final int MAX_TEXT_LENGTH = 16_000;
    private static final int MAX_MENTIONS = 50;
    private final MentionMapper mentions;

    CommentBody(MentionMapper mentions) {
        this.mentions = mentions;
    }

    void validate(List<Segment> segments) {
        int length = 0;
        boolean meaningful = false;
        var users = new TreeSet<Long>();
        for (Segment segment : segments) {
            if ("text".equals(segment.type()) && segment.text() != null && segment.userId() == null) {
                length += segment.text().length();
                meaningful |= !segment.text().isBlank();
            } else if ("mention".equals(segment.type()) && segment.text() == null
                    && segment.userId() != null && segment.userId() > 0) {
                users.add(segment.userId());
                meaningful = true;
            } else {
                throw CommentErrors.invalid("body", "正文仅支持文本和人员提及");
            }
            if (length > MAX_TEXT_LENGTH || users.size() > MAX_MENTIONS) {
                throw CommentErrors.invalid("body", "评论正文过长或提及人员过多");
            }
        }
        if (!meaningful) {
            throw CommentErrors.invalid("body", "请输入评论内容");
        }
    }

    Prepared prepare(List<Segment> segments, Map<Long, String> prior, long actorId, Long replyAuthor) {
        var consulted = new TreeSet<Long>();
        for (var segment : segments) {
            if (segment.userId() != null && !prior.containsKey(segment.userId())) {
                consulted.add(segment.userId());
            }
        }
        if (replyAuthor != null && replyAuthor != actorId) {
            consulted.add(replyAuthor);
        }
        var active = mentions.lockActiveNames(consulted);
        var snapshots = new LinkedHashMap<Long, String>();
        var reasons = new TreeMap<Long, Integer>();
        collectMentions(segments, prior, actorId, active, snapshots, reasons);
        if (replyAuthor != null && replyAuthor != actorId && active.containsKey(replyAuthor)) {
            reasons.merge(replyAuthor, CommentNotifications.REPLY, (first, second) -> first | second);
        }
        var body = segments.stream().map(segment -> new RenderedSegment(segment.type(), segment.text(),
                segment.userId(), snapshots.get(segment.userId()))).toList();
        return new Prepared(body, snapshots, reasons);
    }

    private static void collectMentions(List<Segment> segments, Map<Long, String> prior, long actorId,
                                        Map<Long, String> active, Map<Long, String> snapshots,
                                        Map<Long, Integer> reasons) {
        for (var segment : segments) {
            Long id = segment.userId();
            if (id == null || snapshots.containsKey(id)) {
                continue;
            }
            String name = prior.get(id);
            if (name == null) {
                name = active.get(id);
                if (name == null) {
                    throw CommentErrors.mentionUnavailable(id);
                }
                if (id != actorId) {
                    reasons.put(id, CommentNotifications.MENTION);
                }
            }
            snapshots.put(id, name);
        }
    }

    record Prepared(List<RenderedSegment> body, Map<Long, String> snapshots, Map<Long, Integer> reasons) {
    }
}
