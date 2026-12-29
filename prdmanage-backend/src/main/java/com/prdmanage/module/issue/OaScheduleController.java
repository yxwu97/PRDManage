package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.OaScheduleTypes.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/oa-sync/schedule")
class OaScheduleController {
    private final OaScheduleService service;
    OaScheduleController(OaScheduleService service) { this.service=service; }

    private void requireAdmin(CurrentUser actor) {
        if (actor==null) throw new ApiException(HttpStatus.UNAUTHORIZED,"UNAUTHORIZED","请登录");
        if (!actor.systemAdmin()) throw new ApiException(HttpStatus.FORBIDDEN,"FORBIDDEN","仅系统管理员可查看和配置每日同步");
    }

    @GetMapping
    Result<Settings> get(@AuthenticationPrincipal CurrentUser actor) {
        requireAdmin(actor);
        return Result.ok(service.get());
    }

    @PostMapping
    Result<Settings> save(@AuthenticationPrincipal CurrentUser actor,@RequestBody JsonNode input) {
        requireAdmin(actor);
        return Result.ok(service.save(actor,input));
    }

    @GetMapping("/rounds")
    Result<PageResult<Round>> rounds(@AuthenticationPrincipal CurrentUser actor,
            @RequestParam(defaultValue="1") int pageNum,@RequestParam(defaultValue="10") int pageSize) {
        requireAdmin(actor);
        return Result.ok(service.rounds(pageNum,pageSize));
    }

    @GetMapping("/rounds/{roundId}")
    Result<Detail> detail(@AuthenticationPrincipal CurrentUser actor,@PathVariable long roundId) {
        requireAdmin(actor);
        return Result.ok(service.detail(roundId));
    }
}
