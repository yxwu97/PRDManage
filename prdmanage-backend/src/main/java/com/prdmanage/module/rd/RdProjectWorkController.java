package com.prdmanage.module.rd;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.rd.RdTypes.Member;
import com.prdmanage.module.rd.RdTypes.MemberWrite;
import com.prdmanage.module.rd.RdTypes.PackageWrite;
import com.prdmanage.module.rd.RdTypes.Task;
import com.prdmanage.module.rd.RdTypes.TaskDetail;
import com.prdmanage.module.rd.RdTypes.TaskPackage;
import com.prdmanage.module.rd.RdTypes.TaskStatus;
import com.prdmanage.module.rd.RdTypes.TaskWrite;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@Validated
@RestController
@RequestMapping("/api/rd-projects/{projectId}")
class RdProjectWorkController {
    private final RdTaskPackageService packages;
    private final RdMemberService members;
    private final RdTaskService tasks;

    RdProjectWorkController(RdTaskPackageService packages, RdMemberService members, RdTaskService tasks) {
        this.packages = packages;
        this.members = members;
        this.tasks = tasks;
    }

    @GetMapping("/members")
    Result<PageResult<Member>> members(@AuthenticationPrincipal CurrentUser actor,
                                      @PathVariable @Positive long projectId,
                                      @RequestParam(defaultValue = "1") int pageNum,
                                      @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(members.list(actor, projectId, pageNum, pageSize));
    }

    @GetMapping("/members/{userId}")
    Result<Member> member(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                          @PathVariable @Positive long userId) {
        return Result.ok(members.detail(actor, projectId, userId));
    }

    @PostMapping("/members")
    Result<Member> addMember(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                             @Valid @RequestBody MemberWrite input) {
        return Result.ok(members.create(actor, projectId, input));
    }

    @PutMapping("/members/{userId}")
    Result<Member> editMember(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                              @PathVariable @Positive long userId, @Valid @RequestBody MemberWrite input) {
        return Result.ok(members.update(actor, projectId, userId, input));
    }

    @DeleteMapping("/members/{userId}")
    Result<Void> removeMember(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                             @PathVariable @Positive long userId) {
        members.delete(actor, projectId, userId);
        return Result.ok(null);
    }

    @GetMapping("/task-packages")
    Result<PageResult<TaskPackage>> packages(@AuthenticationPrincipal CurrentUser actor,
                                             @PathVariable @Positive long projectId,
                                             @RequestParam(defaultValue = "1") int pageNum,
                                             @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(packages.list(actor, projectId, pageNum, pageSize));
    }

    @GetMapping("/task-packages/{packageId}")
    Result<TaskPackage> pack(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                             @PathVariable @Positive long packageId) {
        return Result.ok(packages.detail(actor, projectId, packageId));
    }

    @PostMapping("/task-packages")
    Result<TaskPackage> createPackage(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                      @Valid @RequestBody PackageWrite input) {
        return Result.ok(packages.create(actor, projectId, input));
    }

    @PutMapping("/task-packages/{packageId}")
    Result<TaskPackage> editPackage(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                    @PathVariable @Positive long packageId, @Valid @RequestBody PackageWrite input) {
        return Result.ok(packages.update(actor, projectId, packageId, input));
    }

    @GetMapping("/tasks")
    Result<PageResult<Task>> tasks(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                  @RequestParam(required = false) String q,
                                  @RequestParam(required = false) @Positive Long packageId,
                                  @RequestParam(required = false) @Positive Long ownerId,
                                  @RequestParam(required = false) TaskStatus status,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                  LocalDate plannedEndBefore,
                                  @RequestParam(defaultValue = "false") boolean mine,
                                  @RequestParam(required = false) String sort,
                                  @RequestParam(defaultValue = "1") int pageNum,
                                  @RequestParam(defaultValue = "10") int pageSize) {
        var filter = new RdTaskFilter(q, projectId, packageId, ownerId, status, plannedEndBefore, mine, true);
        return Result.ok(tasks.list(actor, filter, sort, pageNum, pageSize));
    }

    @PostMapping("/tasks")
    Result<TaskDetail> createTask(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                  @Valid @RequestBody TaskWrite input) {
        return Result.ok(tasks.create(actor, projectId, input));
    }
}
