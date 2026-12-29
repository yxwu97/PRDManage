package com.prdmanage.module.issue;
import org.springframework.web.bind.annotation.PostMapping;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/oa-sync/settings")
class OaSyncSettingsController {
    private final OaSyncSettingsService settings;

    OaSyncSettingsController(OaSyncSettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    Result<OaSyncSettingsService.Settings> get(@AuthenticationPrincipal CurrentUser actor) {
        settings.requireManager(actor);
        return Result.ok(settings.get());
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping
    Result<OaSyncSettingsService.Settings> save(@AuthenticationPrincipal CurrentUser actor,
                                                 @RequestBody OaSyncSettingsService.Write input) {
        settings.requireManager(actor);
        return Result.ok(settings.save(actor, input));
    }
}
