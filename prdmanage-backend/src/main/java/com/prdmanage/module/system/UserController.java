package com.prdmanage.module.system;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.sequence.SequenceKey;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.system.SystemDtos.User;
import com.prdmanage.module.system.SystemDtos.RoleWrite;
import com.prdmanage.module.system.SystemDtos.UserAuthorization;
import com.prdmanage.module.system.SystemDtos.PasswordReset;
import com.prdmanage.module.system.SystemDtos.UserCreate;
import com.prdmanage.module.system.SystemDtos.UserOption;
import com.prdmanage.module.system.SystemDtos.UserWrite;
import com.prdmanage.module.system.SystemDtos.Version;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
class UserController {

    private final UserService service;

    private final NumberSequenceService numbers;

    UserController(UserService service, NumberSequenceService numbers) {
        this.numbers = numbers;
        this.service = service;
    }

    @GetMapping
    Result<PageResult<User>> list(@RequestParam(required = false) @Size(max = 120) String q,
                                  @RequestParam(required = false) String status,
                                  @RequestParam(required = false) @Positive Long departmentId,
                                  @RequestParam(required = false) @Positive Long roleId,
                                  @RequestParam(defaultValue = "1") int pageNum,
                                  @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.list(q, status, departmentId, roleId, pageNum, pageSize));
    }

    @GetMapping("/options")
    Result<PageResult<UserOption>> options(@RequestParam(required = false) @Size(max = 120) String q,
                                           @RequestParam(required = false) @Positive Long userId,
                                           @RequestParam(defaultValue = "false") boolean includeInactive,
                                           @RequestParam(defaultValue = "1") int pageNum,
                                           @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.options(q, userId, includeInactive, pageNum, pageSize));
    }

    @GetMapping("/{id}")
    Result<User> get(@PathVariable @Positive long id) {
        return Result.ok(service.get(id));
    }

    @GetMapping("/{id}/authorization")
    Result<UserAuthorization> authorization(@PathVariable @Positive long id) {
        return Result.ok(service.authorization(id));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}/roles")
    Result<User> setRoles(@PathVariable @Positive long id, @Valid @RequestBody RoleWrite data,
                          @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.setRoles(id, data, actor.id()));
    }

    @PostMapping
    ResponseEntity<Result<User>> create(@Valid @RequestBody UserCreate data,
                                        @AuthenticationPrincipal CurrentUser actor) {
        var employment = UserEmployment.DEFAULT.merge(data.employmentStatus(), data.hireDate(), data.departureDate());
        String adminNumber = Boolean.TRUE.equals(data.systemAdmin()) ? numbers.next(SequenceKey.OA_USER) : null;
        return sensitive(service.create(data, actor.id(), adminNumber, employment));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}")
    Result<User> update(@PathVariable @Positive long id, @Valid @RequestBody UserWrite data,
                        @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.update(id, data, actor.id()));
    }

    @PostMapping("/{id}/disable")
    Result<User> disable(@PathVariable @Positive long id, @Valid @RequestBody Version data,
                         @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.disable(id, data.version(), actor.id()));
    }

    @PostMapping("/{id}/enable")
    ResponseEntity<Result<User>> enable(@PathVariable @Positive long id, @Valid @RequestBody Version data,
                                        @AuthenticationPrincipal CurrentUser actor) {
        return sensitive(service.enable(id, data.version(), actor.id()));
    }

    @PostMapping("/{id}/password-reset")
    ResponseEntity<Result<User>> reset(@PathVariable @Positive long id, @Valid @RequestBody PasswordReset data,
                                       @AuthenticationPrincipal CurrentUser actor) {
        return sensitive(service.reset(id, data, actor.id()));
    }

    private ResponseEntity<Result<User>> sensitive(User result) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.ok(result));
    }
}
