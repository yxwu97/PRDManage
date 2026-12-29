package com.prdmanage.module.inbox;
import org.springframework.web.bind.annotation.PostMapping;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.inbox.InboxTypes.Message;
import com.prdmanage.module.inbox.InboxTypes.UnreadCount;
import jakarta.validation.constraints.Positive;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/inbox")
class InboxController {
    private final InboxService inbox;

    InboxController(InboxService inbox) {
        this.inbox = inbox;
    }

    @GetMapping
    Result<PageResult<Message>> list(@AuthenticationPrincipal CurrentUser actor,
                                     @RequestParam(defaultValue = "false") boolean unreadOnly,
                                     @RequestParam(defaultValue = "1") int pageNum,
                                     @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(inbox.list(actor.id(), unreadOnly, pageNum, pageSize));
    }

    @GetMapping("/unread-count")
    Result<UnreadCount> unread(@AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(inbox.unreadCount(actor.id()));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}/read")
    Result<Message> read(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(inbox.read(actor.id(), id));
    }
}
