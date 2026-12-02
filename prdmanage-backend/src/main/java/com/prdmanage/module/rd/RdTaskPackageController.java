package com.prdmanage.module.rd;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.rd.RdTypes.TaskPackage;
import jakarta.validation.constraints.Positive;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/task-packages")
class RdTaskPackageController {
    private final RdTaskPackageService packages;

    RdTaskPackageController(RdTaskPackageService packages) {
        this.packages = packages;
    }

    @GetMapping
    Result<PageResult<TaskPackage>> list(@AuthenticationPrincipal CurrentUser actor,
                                        @RequestParam(required = false) String q,
                                        @RequestParam(required = false) @Positive Long projectId,
                                        @RequestParam(defaultValue = "1") int pageNum,
                                        @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(packages.listAll(actor, q, projectId, pageNum, pageSize));
    }
}
