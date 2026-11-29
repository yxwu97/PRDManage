package com.prdmanage.module.comment;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.List;

final class CommentTypes {

    private CommentTypes() {
    }

    enum State { ACTIVE, REMOVED }

    enum Action { REPLY, EDIT, DELETE }

    record Segment(String type, String text, Long userId) {
    }

    record Publish(@NotBlank @Size(max = 64) String clientRequestId, @Positive Long parentId,
                   @NotNull @Size(min = 1, max = 200) List<@NotNull @Valid Segment> body,
                   List<@NotNull @Positive Long> attachmentFileIds) {
    }

    record Edit(@NotNull @PositiveOrZero Long version,
                @NotNull @Size(min = 1, max = 200) List<@NotNull @Valid Segment> body) {
    }

    record RenderedSegment(String type, String text, Long userId, String displayName) {
    }

    record Author(long userId, String userNo, String displayName) {
    }

    record Attachment(long fileId, String originalName, String mediaType, long sizeBytes, LocalDateTime createTime) {
    }

    record Comment(long id, Long parentId, Long rootId, int depth, Author author, Author replyToAuthor,
                   List<RenderedSegment> body, List<Attachment> attachments, State state, long version,
                   int replyCount, boolean hasChildren,
                   List<Action> availableActions, LocalDateTime createTime, LocalDateTime updateTime) {
    }

    record ThreadPage(List<Comment> items, String nextCursor) {
    }

    record Anchor(Comment comment, List<Comment> ancestors) {
    }
}
