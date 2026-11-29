package com.prdmanage.module.commentcenter;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.access.CollaborationPage;
import com.prdmanage.module.access.TargetType;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/comment-center")
class CommentCenterController {

    private final CommentCenterService center;

    CommentCenterController(CommentCenterService center) {
        this.center = center;
    }

    @GetMapping("/targets")
    Result<PageResult<CommentCenterService.Target>> targets(@AuthenticationPrincipal CurrentUser actor,
            @RequestParam(required = false) @Size(max = 200) String q,
            @RequestParam(required = false) String objectType, @RequestParam(required = false) TargetType targetType,
            @RequestParam(required = false) @Positive Long targetId,
            @RequestParam(defaultValue = "1") int pageNum, @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(center.targets(actor, q, objectType, targetType, targetId, new CollaborationPage(pageNum, pageSize)));
    }
}
