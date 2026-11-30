package com.prdmanage.module.system;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import com.prdmanage.module.system.SystemDtos.PersonProfile;
import jakarta.validation.constraints.Positive;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PersonProfileController {

    private final PersonProfileService service;

    PersonProfileController(PersonProfileService service) {
        this.service = service;
    }

    @GetMapping("/api/users/{id}/profile")
    Result<PersonProfile> profile(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long id) {
        return Result.ok(service.profile(actor, id));
    }
}
