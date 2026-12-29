package com.prdmanage.module.auth;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
class AuthController {

    private final AuthService auth;
    private final TrustedSourceAddress source;

    AuthController(AuthService auth, TrustedSourceAddress source) {
        this.auth = auth;
        this.source = source;
    }

    @PostMapping("/login")
    ResponseEntity<Result<AuthDtos.Session>> login(@Valid @RequestBody AuthDtos.Login request, HttpServletRequest http) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.ok(auth.login(request, source.resolve(http))));
    }

    @GetMapping("/me")
    ResponseEntity<Result<AuthDtos.AuthenticatedUser>> me(@AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.ok(auth.authenticatedUser(user)));
    }

    @PostMapping("/logout")
    Result<Void> logout(@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        auth.logout(authorization);
        return Result.ok(null);
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/password")
    ResponseEntity<Result<Void>> password(@AuthenticationPrincipal CurrentUser user, Authentication authentication,
                                          @Valid @RequestBody AuthDtos.ChangePassword request) {
        auth.changePassword(user.id(), (Long) authentication.getDetails(), request);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.ok(null));
    }
}
