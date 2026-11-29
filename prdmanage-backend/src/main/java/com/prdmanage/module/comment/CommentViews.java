package com.prdmanage.module.comment;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.comment.CommentTypes.Action;
import com.prdmanage.module.comment.CommentTypes.Anchor;
import com.prdmanage.module.comment.CommentTypes.Attachment;
import com.prdmanage.module.comment.CommentTypes.Author;
import com.prdmanage.module.comment.CommentTypes.Comment;
import com.prdmanage.module.comment.CommentTypes.State;
import com.prdmanage.module.comment.CommentTypes.ThreadPage;
import com.prdmanage.module.system.SystemDtos.UserOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CommentViews {
    private final CommentMapper comments;
    private final MentionMapper mentions;
    private final ObjectAccessService access;
    private final CommentJson json;
    private final ThreadCursor cursor;
    private final int maxDepth;

    CommentViews(CommentMapper comments, MentionMapper mentions, ObjectAccessService access, CommentJson json,
                 ThreadCursor cursor, @Value("${prdmanage.comment.max-depth:10}") int maxDepth) {
        if (maxDepth < 1 || maxDepth > Short.MAX_VALUE + 1) {
            throw new IllegalArgumentException("评论最大层数超出可存储范围");
        }
        this.comments = comments;
        this.mentions = mentions;
        this.access = access;
        this.json = json;
        this.cursor = cursor;
        this.maxDepth = maxDepth;
    }

    @Transactional(readOnly = true)
    public ThreadPage list(CurrentUser actor, ObjectKey target, Long parent, String nextCursor, int limit) {
        boolean archived = access.requireReadable(actor, target).archived();
        if (parent != null) {
            row(target, parent);
        }
        var position = cursor.decode(nextCursor, target, parent);
        var page = comments.list(target, parent, position, limit + 1);
        int count = Math.min(page.size(), limit);
        String next = null;
        if (page.size() > count) {
            var end = page.get(count - 1);
            next = cursor.encode(target, parent, end.createTime(), end.id());
        }
        return new ThreadPage(views(actor, page.subList(0, count), archived), next);
    }

    @Transactional(readOnly = true)
    public Anchor anchor(CurrentUser actor, ObjectKey target, long id) {
        boolean archived = access.requireReadable(actor, target).archived();
        var focus = row(target, id);
        var chain = new ArrayList<CommentMapper.Row>();
        chain.add(focus);
        Long parent = focus.parentId();
        while (parent != null) {
            var node = row(target, parent);
            chain.add(node);
            parent = node.parentId();
        }
        var views = views(actor, chain.reversed(), archived);
        return new Anchor(views.getLast(), List.copyOf(views.subList(0, views.size() - 1)));
    }

    @Transactional(readOnly = true)
    public PageResult<UserOption> candidates(CurrentUser actor, ObjectKey target, String keyword,
                                             int pageNum, int pageSize) {
        if (pageNum < 1 || !List.of(10, 20, 50, 100).contains(pageSize)) {
            throw CommentErrors.invalid("pageSize", "候选人分页参数无效");
        }
        var ids = access.preferredUserIds(actor, target).stream().map(String::valueOf)
                .collect(Collectors.joining(",", "[", "]"));
        String pattern = "%" + keyword.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        long offset = (pageNum - 1L) * pageSize;
        var items = mentions.candidates(pattern, ids, offset, pageSize);
        return new PageResult<>(items, mentions.countCandidates(pattern), pageNum, pageSize);
    }

    Comment view(CurrentUser actor, ObjectKey target, long id, boolean archived) {
        return views(actor, List.of(row(target, id)), archived).getFirst();
    }

    private CommentMapper.Row row(ObjectKey target, long id) {
        return comments.view(target, id).orElseThrow(CommentErrors::notFound);
    }

    private List<Comment> views(CurrentUser actor, List<CommentMapper.Row> rows, boolean archived) {
        var activeIds = rows.stream().filter(row -> row.state() == State.ACTIVE).map(CommentMapper.Row::id).toList();
        var attachments = comments.attachments(activeIds);
        return rows.stream().map(row -> view(actor, row, archived, attachments)).toList();
    }

    private Comment view(CurrentUser actor, CommentMapper.Row row, boolean archived,
                         Map<Long, List<Attachment>> attachments) {
        var author = new Author(row.authorId(), row.authorNumber(), row.authorName());
        var replyTo = row.parentAuthorId() == null ? null :
                new Author(row.parentAuthorId(), row.parentAuthorNumber(), row.parentAuthorName());
        var body = row.state() == State.REMOVED ? List.<CommentTypes.RenderedSegment>of() : json.read(row.body());
        return new Comment(row.id(), row.parentId(), row.rootId(), row.depth(), author, replyTo, body,
                attachments.getOrDefault(row.id(), List.of()), row.state(),
                row.version(), row.replyCount(), row.replyCount() > 0, actions(actor, row, archived),
                row.createTime(), row.updateTime());
    }

    private List<Action> actions(CurrentUser actor, CommentMapper.Row row, boolean archived) {
        if (archived || row.state() == State.REMOVED) {
            return List.of();
        }
        var actions = new ArrayList<Action>(3);
        if (row.depth() + 1 < maxDepth) {
            actions.add(Action.REPLY);
        }
        if (row.authorId() == actor.id()) {
            actions.add(Action.EDIT);
        }
        if (row.authorId() == actor.id() || actor.systemAdmin()) {
            actions.add(Action.DELETE);
        }
        return List.copyOf(actions);
    }

    boolean allowsDepth(int depth) {
        return depth < maxDepth;
    }
}
