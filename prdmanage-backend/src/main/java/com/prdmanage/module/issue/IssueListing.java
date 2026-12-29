package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.common.Result;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Both routes accept identical filters. Only the controller selects the source restriction. */
abstract class IssueListing {
    protected final IssueService issues;
    private final boolean operationsOnly;

    IssueListing(IssueService issues, boolean operationsOnly) {
        this.issues = issues;
        this.operationsOnly = operationsOnly;
    }

    @GetMapping
    Result<PageResult<Summary>> list(@AuthenticationPrincipal CurrentUser actor,
                                    @RequestParam(required = false) @Size(max = 200) String q,
                                    @RequestParam(required = false) Type type,
                                    @RequestParam(required = false) List<Status> status,
                                    @RequestParam(required = false) @Positive Long priorityItemId,
                                    @RequestParam(required = false) String moduleItemId,
                                    @RequestParam(required = false) @Positive Long rdProjectId,
                                    @RequestParam(required = false) @Positive Long integrationProjectId,
                                    @RequestParam(required = false) @Positive Long productId,
                                    @RequestParam(required = false) @Positive Long deviceModelId,
                                    @RequestParam(required = false) @Positive Long softwareProductId,
                                    @RequestParam(required = false) @Positive Long proposedBy,
                                    @RequestParam(required = false) String proposedFrom,
                                    @RequestParam(required = false) String proposedTo,
                                    @RequestParam(required = false) @Positive Long ownerId,
                                    @RequestParam(defaultValue = "false") boolean unassignedOwner,
                                    @RequestParam(defaultValue = "false") boolean overdue,
                                    @RequestParam(defaultValue = "false") boolean superOverdue,
                                    @RequestParam(required = false) String completedFrom,
                                    @RequestParam(required = false) String completedTo,
                                    @RequestParam(required = false) @Positive Long userId,
                                    @RequestParam(defaultValue = "false") boolean unlinked,
                                    @RequestParam(required = false) String oaPending,
                                    @RequestParam(required = false) String sort,
                                    @RequestParam(defaultValue = "1") int pageNum,
                                    @RequestParam(defaultValue = "10") int pageSize) {
        LocalDate from = IssueFilter.proposedDate(proposedFrom, "proposedFrom");
        LocalDate to = IssueFilter.proposedDate(proposedTo, "proposedTo");
        var filter = new IssueFilter(q, type, status, priorityItemId, moduleItemId, rdProjectId,
                integrationProjectId, productId, deviceModelId, softwareProductId, proposedBy, ownerId,
                unassignedOwner, overdue, userId, unlinked, oaPending, from, to, superOverdue,
                IssueFilter.proposedDate(completedFrom, "completedFrom"),
                IssueFilter.proposedDate(completedTo, "completedTo"));
        return Result.ok(issues.list(actor, filter, sort, pageNum, pageSize, operationsOnly));
    }
}
