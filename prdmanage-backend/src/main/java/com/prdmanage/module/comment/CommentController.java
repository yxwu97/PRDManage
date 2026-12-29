package com.prdmanage.module.comment;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.comment.CommentTypes.Anchor;
import com.prdmanage.module.comment.CommentTypes.Comment;
import com.prdmanage.module.comment.CommentTypes.Edit;
import com.prdmanage.module.comment.CommentTypes.Publish;
import com.prdmanage.module.comment.CommentTypes.ThreadPage;
import com.prdmanage.module.system.SystemDtos.UserOption;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping({
    "/api/{resource:rd-projects|tasks|issues|presales-supports|software-products|device-models|integration-projects|integration-tasks|performance-adjustments}/{targetId}/comments",
    "/api/products/{resource:hardware}/{targetId}/comments"
})
class CommentController {
    private final CommentService comments;
    private final CommentViews views;

    CommentController(CommentService comments, CommentViews views) {
        this.comments = comments;
        this.views = views;
    }

    @GetMapping
    Result<ThreadPage> list(@AuthenticationPrincipal CurrentUser actor, @PathVariable String resource,
                            @PathVariable @Positive long targetId, @RequestParam(required = false) String cursor,
                            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int limit) {
        return Result.ok(views.list(actor, key(resource, targetId), null, cursor, limit));
    }

    @GetMapping("/{commentId}/replies")
    Result<ThreadPage> replies(@AuthenticationPrincipal CurrentUser actor, @PathVariable String resource,
                               @PathVariable @Positive long targetId, @PathVariable @Positive long commentId,
                               @RequestParam(required = false) String cursor,
                               @RequestParam(defaultValue = "10") @Min(1) @Max(100) int limit) {
        return Result.ok(views.list(actor, key(resource, targetId), commentId, cursor, limit));
    }

    @PostMapping
    Result<Comment> publish(@AuthenticationPrincipal CurrentUser actor, @PathVariable String resource,
                            @PathVariable @Positive long targetId, @Valid @RequestBody Publish input) {
        return Result.ok(comments.publish(actor, key(resource, targetId), input));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{commentId}")
    Result<Comment> edit(@AuthenticationPrincipal CurrentUser actor, @PathVariable String resource,
                         @PathVariable @Positive long targetId, @PathVariable @Positive long commentId,
                         @Valid @RequestBody Edit input) {
        return Result.ok(comments.edit(actor, key(resource, targetId), commentId, input));
    }

    @DeleteMapping("/{commentId}")
    Result<Comment> remove(@AuthenticationPrincipal CurrentUser actor, @PathVariable String resource,
                           @PathVariable @Positive long targetId, @PathVariable @Positive long commentId) {
        return Result.ok(comments.remove(actor, key(resource, targetId), commentId));
    }

    @GetMapping("/{commentId}/anchor")
    Result<Anchor> anchor(@AuthenticationPrincipal CurrentUser actor, @PathVariable String resource,
                         @PathVariable @Positive long targetId, @PathVariable @Positive long commentId) {
        return Result.ok(views.anchor(actor, key(resource, targetId), commentId));
    }

    @GetMapping("/mention-candidates")
    Result<PageResult<UserOption>> candidates(
            @AuthenticationPrincipal CurrentUser actor, @PathVariable String resource,
            @PathVariable @Positive long targetId, @RequestParam(defaultValue = "") @Size(max = 120) String q,
            @RequestParam(defaultValue = "1") int pageNum, @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(views.candidates(actor, key(resource, targetId), q, pageNum, pageSize));
    }

    private static ObjectKey key(String resource, long targetId) {
        TargetType type = switch (resource) {
            case "rd-projects" -> TargetType.RD_PROJECT;
            case "tasks" -> TargetType.RD_TASK;
            case "issues" -> TargetType.ISSUE;
            case "presales-supports" -> TargetType.PRESALES_SUPPORT;
            case "hardware" -> TargetType.HARDWARE_PRODUCT;
            case "software-products" -> TargetType.SOFTWARE_PRODUCT;
            case "device-models" -> TargetType.DEVICE_MODEL;
            case "integration-projects" -> TargetType.INTEGRATION_PROJECT;
            case "integration-tasks" -> TargetType.INTEGRATION_TASK;
            case "performance-adjustments" -> TargetType.PERFORMANCE_ADJUSTMENT;
            default -> throw CommentErrors.notFound();
        };
        return new ObjectKey(type, targetId);
    }
}
