package com.prdmanage.module.system;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.system.SystemDtos.Department;
import com.prdmanage.module.system.SystemDtos.DepartmentTree;
import com.prdmanage.module.system.SystemDtos.DepartmentWrite;
import com.prdmanage.module.system.SystemDtos.MoveDepartment;
import com.prdmanage.module.system.SystemDtos.RoleWrite;
import com.prdmanage.module.system.SystemDtos.User;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/departments")
class DepartmentController {

    private final DepartmentService service;

    DepartmentController(DepartmentService service) {
        this.service = service;
    }

    @GetMapping
    Result<PageResult<Department>> list(@RequestParam(required = false) @Size(max = 120) String q,
                                       @RequestParam(required = false) String status,
                                       @RequestParam(required = false) @Positive Long roleId,
                                       @RequestParam(defaultValue = "1") int pageNum,
                                       @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.list(q, status, roleId, pageNum, pageSize));
    }

    @GetMapping("/tree")
    Result<List<DepartmentTree>> tree() {
        return Result.ok(service.tree());
    }

    @GetMapping("/{id}")
    Result<Department> get(@PathVariable @Positive long id) {
        return Result.ok(service.get(id));
    }

    @GetMapping("/{id}/users")
    Result<PageResult<User>> users(@PathVariable @Positive long id,
                                   @RequestParam(required = false) @Size(max = 120) String q,
                                   @RequestParam(required = false) String status,
                                   @RequestParam(defaultValue = "1") int pageNum,
                                   @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.users(id, q, status, pageNum, pageSize));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}/roles")
    Result<Department> setRoles(@PathVariable @Positive long id, @Valid @RequestBody RoleWrite data,
                                @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.setRoles(id, data, actor.id()));
    }

    @PostMapping
    Result<Department> create(@Valid @RequestBody DepartmentWrite data, @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.create(data, actor.id()));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}")
    Result<Department> update(@PathVariable @Positive long id, @Valid @RequestBody DepartmentWrite data,
                              @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.update(id, data, actor.id()));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/{id}/parent")
    Result<Department> move(@PathVariable @Positive long id, @Valid @RequestBody MoveDepartment data,
                            @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.move(id, data, actor.id()));
    }
}
