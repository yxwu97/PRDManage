package com.prdmanage.module.system.role;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.system.role.RoleTypes.Role;
import com.prdmanage.module.system.role.RoleTypes.RoleMembers;
import com.prdmanage.module.system.role.RoleTypes.RoleOption;
import com.prdmanage.module.system.role.RoleTypes.RoleVersion;
import com.prdmanage.module.system.role.RoleTypes.RoleWrite;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/roles")
class RoleController {

    private final RoleService service;

    RoleController(RoleService service) {
        this.service = service;
    }

    @GetMapping
    Result<PageResult<Role>> list(@RequestParam(required = false) @Size(max = 120) String q,
                                 @RequestParam(required = false) String roleSource,
                                 @RequestParam(required = false) String status,
                                 @RequestParam(defaultValue = "1") int pageNum,
                                 @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.list(q, roleSource, status, pageNum, pageSize));
    }

    @GetMapping("/options")
    Result<List<RoleOption>> options() {
        return Result.ok(service.options());
    }

    @GetMapping("/{id}")
    Result<Role> get(@PathVariable @Positive long id) {
        return Result.ok(service.get(id));
    }

    @PostMapping
    Result<Role> create(@Valid @RequestBody RoleWrite data, @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.create(data, actor.id()));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id:[0-9]+}")
    Result<Role> update(@PathVariable @Positive long id, @Valid @RequestBody RoleWrite data,
                        @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.update(id, data, actor.id()));
    }

    @PostMapping("/{id}/enable")
    Result<Role> enable(@PathVariable @Positive long id, @Valid @RequestBody RoleVersion data,
                        @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.setActive(id, data.version(), true, actor.id()));
    }

    @PostMapping("/{id}/disable")
    Result<Role> disable(@PathVariable @Positive long id, @Valid @RequestBody RoleVersion data,
                         @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.setActive(id, data.version(), false, actor.id()));
    }

    @DeleteMapping("/{id}")
    Result<Void> delete(@PathVariable @Positive long id, @RequestParam @PositiveOrZero long version,
                        @AuthenticationPrincipal CurrentUser actor) {
        service.delete(id, version, actor.id());
        return Result.ok(null);
    }

    @GetMapping("/{id}/members")
    Result<RoleMembers> members(@PathVariable @Positive long id) {
        return Result.ok(service.members(id));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}/members")
    Result<RoleMembers> saveMembers(@PathVariable @Positive long id, @Valid @RequestBody RoleMembers input,
                                    @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.saveMembers(id, input, actor.id()));
    }
}
