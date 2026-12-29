package com.prdmanage.module.rd;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import com.prdmanage.module.rd.RdTypes.Member;
import com.prdmanage.module.rd.RdTypes.MemberWrite;
import com.prdmanage.module.rd.RdTypes.PackageWrite;
import com.prdmanage.module.rd.RdTypes.RdGanttGraph;
import com.prdmanage.module.rd.RdTypes.Role;
import com.prdmanage.module.rd.RdTypes.Task;
import com.prdmanage.module.rd.RdTypes.TaskDetail;
import com.prdmanage.module.rd.RdTypes.TaskPackage;
import com.prdmanage.module.rd.RdTypes.TaskWrite;
import com.prdmanage.module.rd.RdTypes.UnpackagedTaskSummary;
import com.prdmanage.module.system.SecurityAuditEvents.GanttFormat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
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
    private final RdGanttService gantt;

    RdProjectWorkController(RdTaskPackageService packages, RdMemberService members, RdTaskService tasks,
                            RdGanttService gantt) {
        this.packages = packages;
        this.members = members;
        this.tasks = tasks;
        this.gantt = gantt;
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

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/members/{userId}")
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

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/task-packages/{packageId}")
    Result<TaskPackage> editPackage(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                    @PathVariable @Positive long packageId, @Valid @RequestBody PackageWrite input) {
        return Result.ok(packages.update(actor, projectId, packageId, input));
    }

    @DeleteMapping("/task-packages/{packageId}")
    Result<Void> deletePackage(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                               @PathVariable @Positive long packageId, @RequestParam @PositiveOrZero long version) {
        packages.delete(actor, projectId, packageId, version);
        return Result.ok(null);
    }

    @GetMapping("/gantt")
    Result<RdGanttGraph> gantt(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                              @RequestParam(required = false) @Positive Long packageId) {
        return Result.ok(gantt.read(actor, projectId, packageId));
    }

    @PostMapping("/gantt/output-audit")
    Result<Void> auditGantt(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                           @Valid @RequestBody GanttOutput input) {
        gantt.auditOutput(actor, projectId, input.packageId(), GanttFormat.valueOf(input.format()));
        return Result.ok(null);
    }

    record GanttOutput(@Positive Long packageId, @NotNull @Pattern(regexp = "PNG|PDF|PRINT") String format) {}

    @GetMapping("/tasks")
    Result<PageResult<Task>> tasks(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                  @RequestParam(required = false) String q,
                                  @RequestParam(required = false) @Positive Long packageId,
                                  @RequestParam(required = false) @Positive Long ownerId,
                                  @RequestParam(required = false) String status,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                  LocalDate plannedEndBefore,
                                  @RequestParam(defaultValue = "false") boolean mine,
                                  @RequestParam(defaultValue = "false") boolean overdue,
                                  @RequestParam(defaultValue = "false") boolean superOverdue,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                  LocalDate completedFrom,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                  LocalDate completedTo,
                                  @RequestParam(required = false) @Positive Long participantId,
                                  @RequestParam(required = false) Role participantRole,
                                  @RequestParam(defaultValue = "false") boolean unpackaged,
                                  @RequestParam(defaultValue = "false") boolean unassignedOwner,
                                  @RequestParam(defaultValue = "false") boolean visibleProjectOnly,
                                  @RequestParam(defaultValue = "false") boolean activeProjectOnly,
                                  @RequestParam(required = false) String sort,
                                  @RequestParam(defaultValue = "1") int pageNum,
                                  @RequestParam(defaultValue = "10") int pageSize) {
        var filter = new RdTaskFilter(q, projectId, packageId, ownerId, RdTaskFilter.parseStatuses(status),
                plannedEndBefore, mine, true, overdue, superOverdue, completedFrom, completedTo,
                participantId, participantRole, unpackaged, unassignedOwner, visibleProjectOnly, activeProjectOnly,
                false, null);
        return Result.ok(tasks.list(actor, filter, sort, pageNum, pageSize));
    }

    @GetMapping("/tasks/unpackaged-summary")
    Result<UnpackagedTaskSummary> unpackagedSummary(@AuthenticationPrincipal CurrentUser actor,
                                                   @PathVariable @Positive long projectId) {
        return Result.ok(tasks.unpackagedSummary(actor, projectId));
    }

    @PostMapping("/tasks")
    Result<TaskDetail> createTask(@AuthenticationPrincipal CurrentUser actor, @PathVariable @Positive long projectId,
                                  @Valid @RequestBody TaskWrite input) {
        return Result.ok(tasks.create(actor, projectId, input));
    }
}
