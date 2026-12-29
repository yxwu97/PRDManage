package com.prdmanage.module.system.permission;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.system.permission.PermissionCatalog.Module;
import com.prdmanage.module.system.permission.PermissionService.MatrixRow;
import com.prdmanage.module.system.permission.PermissionService.ModuleWrite;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/permissions")
class PermissionController {

    private final PermissionService service;

    PermissionController(PermissionService service) {
        this.service = service;
    }

    @GetMapping("/catalog")
    Result<List<Module>> catalog() {
        return Result.ok(PermissionCatalog.modules());
    }

    @GetMapping("/matrix")
    Result<PageResult<MatrixRow>> matrix(@RequestParam(required = false) @Positive Long roleId,
                                      @RequestParam(required = false) String moduleCode,
                                      @RequestParam(defaultValue = "1") int pageNum,
                                      @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(service.matrix(roleId, moduleCode, pageNum, pageSize));
    }

    @GetMapping("/roles/{roleId}/modules/{moduleCode}")
    Result<MatrixRow> get(@PathVariable @Positive long roleId, @PathVariable String moduleCode) {
        return Result.ok(service.get(roleId, moduleCode));
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/roles/{roleId}/modules/{moduleCode}")
    Result<MatrixRow> save(@PathVariable @Positive long roleId, @PathVariable String moduleCode,
                           @Valid @RequestBody ModuleWrite input, @AuthenticationPrincipal CurrentUser actor) {
        return Result.ok(service.save(roleId, moduleCode, input, actor.id()));
    }
}
