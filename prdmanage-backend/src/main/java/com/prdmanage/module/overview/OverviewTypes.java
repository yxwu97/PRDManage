package com.prdmanage.module.overview;

import com.prdmanage.common.PageResult;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

final class OverviewTypes {
    static final List<String> SOURCES = List.of("RD_TASK", "REQUIREMENT", "BUG", "INTEGRATION_TASK");
    static final List<String> COCKPIT_SOURCES = List.of("RD_PROJECT", "RD_TASK_PACKAGE", "RD_TASK", "REQUIREMENT", "BUG",
            "INTEGRATION_PROJECT", "INTEGRATION_TASK");

    private OverviewTypes() {}

    enum Source { ALL, RD_TASK, REQUIREMENT, BUG, INTEGRATION_TASK }
    enum Duty { ALL, HANDLE, REVIEW, VERIFY_CLOSE }
    enum Due { ALL, OVERDUE, DUE_7, OVERDUE_OR_DUE_7 }
    enum Category { ALL, OVERDUE, DUE_THIS_WEEK, WARRANTY_90 }
    enum ObjectType { RD_PROJECT, RD_TASK_PACKAGE, RD_TASK, INTEGRATION_TASK, INTEGRATION_PROJECT, TASKS, ISSUE }
    enum ProjectType { RD_PROJECT, INTEGRATION_PROJECT }
    enum Health { AT_RISK }
    enum IssueSort { PROPOSED_DESC, PRIORITY }
    enum PresalesSort { PROPOSED_DESC, IMPORTANCE }
    enum RdSort { PLANNED_END_ASC, UPDATE_DESC }

    record ProjectsQuery(String q, Integer pageNum, Integer pageSize) {}
    record ProjectQuery(ProjectType projectType, Long projectId) {}
    record IssueMetricsQuery(String projectType, String projectId, List<String> ownerIds, String ownerId,
                             String unassigned, String includeTotal, String includeInactive) {}
    record WorkQuery(Source source, Duty duty, Due due, Integer pageNum, Integer pageSize) {}
    record WorkbenchIssueQuery(Integer pageNum, Integer pageSize, IssueSort sort) {}
    record WorkbenchPresalesQuery(Integer pageNum, Integer pageSize, PresalesSort sort) {}
    record WorkbenchRdQuery(Integer pageNum, Integer pageSize, RdSort sort) {}
    record AlertQuery(ProjectType projectType, Long projectId, Category category, ObjectType objectType,
                      Long ownerId, Boolean unassigned, Health health, Integer pageNum, Integer pageSize) {}

    record ProjectKey(ProjectType targetType, long targetId) {}
    record ProjectRow(ProjectType projectType, long id, String code, String name) {
        ProjectOption option() {
            return new ProjectOption(new ProjectKey(projectType, id), code, name);
        }
    }
    record ProjectOption(ProjectKey projectKey, String code, String name) {}
    record Projects(Instant asOf, LocalDate businessDate, List<String> enabledSources,
                    List<ProjectOption> items, int total, int pageNum, int pageSize) {}
    record TodoRow(String targetType, long targetId, String source, String code, String title,
                   ProjectType projectType, Long projectId,
                   String projectName, boolean handle, boolean review, boolean verifyClose, String status,
                   LocalDate dueDate) {}
    record Todo(String targetType, long targetId, String source, String code, String title, ProjectKey projectKey,
                String projectName, List<String> duties, String status, LocalDate dueDate, String deadlineState,
                Integer overdueDays) {}
    record WorkCounts(int all, int handle, int review, int verifyClose, int overdue, int dueIn7) {}
    record Reminders(List<Todo> items, int total) {}
    record Workbench(Instant asOf, LocalDate businessDate, List<String> enabledSources, WorkCounts counts,
                     PageResult<Todo> todos, Reminders reminders) {}
    record CurrentIssueOwner(Long userId, String displayName, String userNo, int openCount, int overdueCount) {}
    record PeriodIssueOwner(Long userId, String displayName, String userNo, int completedCount, int incompleteCount) {}
    record IssuePeriod(int total, List<PeriodIssueOwner> byOwner) {}
    record IssuePeriods(IssuePeriod month, IssuePeriod year) {}
    record RecentIssue(long id, long version, String issueNo, String title, String type, String status,
                       Long priorityItemId, String priorityLabel, LocalDate proposedOn, boolean hasOaSource) {}
    record WorkbenchIssues(Instant asOf, LocalDate businessDate, int openCount, List<CurrentIssueOwner> currentByOwner,
                           IssuePeriods periods, List<IssueMonthly> monthly, PageResult<RecentIssue> recent) {}
    record RecentPresales(long id, String supportNo, String title, String status, Long importanceItemId,
                          String importanceLabel, LocalDate proposedOn, LocalDate expectedCompletionDate,
                          LocalDate requiredCompletionDate) {}
    record WorkbenchPresales(Instant asOf, LocalDate businessDate, int openCount,
                             List<CurrentIssueOwner> currentByOwner, IssuePeriods periods,
                             List<IssueMonthly> monthly, PageResult<RecentPresales> recent) {}
    record ActiveRdProject(long id, String projectNo, String name, String status, Long managerId, String managerName,
                           LocalDate plannedEndDate, int taskCount, int completedCount, int uncompletedCount,
                           int overdueCount) {}
    record CurrentRdOwner(Long userId, String displayName, String userNo, int uncompletedCount, int overdueCount) {}
    record RecentRdTask(long id, String taskNo, String name, String status, long projectId, String projectName,
                        LocalDate plannedEndDate, boolean overdue) {}
    record WorkbenchRd(Instant asOf, LocalDate businessDate, int activeProjectCount, List<ActiveRdProject> activeProjects,
                       int uncompletedTaskCount, List<CurrentRdOwner> currentByOwner, IssuePeriods periods,
                       List<IssueMonthly> monthly, PageResult<RecentRdTask> recent) {}

    record TaskCount(int rdTask, int integrationTask) {}
    record IssueCount(int requirement, int bug) {}
    record HealthCount(int healthy, int attention, int highRisk, int total) {}
    record WarrantyCount(int projects, int devices) {}
    record PresalesCount(int total, int incomplete) {}
    record PresalesSummary(int total, int incomplete, int monthTotal, int monthCompleted) {}
    record Metrics(TaskCount overdueTasks, IssueCount unassignedIssues, HealthCount rdProjectHealth,
                   WarrantyCount warranty90, PresalesCount presalesSupports) {}
    record LoadValues(int total, int overdue) {}
    record MemberLoad(long ownerId, String displayName, LoadValues rdTask, LoadValues integrationTask) {}
    record ModuleBugs(Long moduleItemId, String moduleName, int count) {}

    record Owner(long userId, String displayName, String userNo) {}
    record AlertRow(String category, String objectType, long objectId, String code, String title,
                    ProjectType projectType, Long projectId, String projectName, LocalDate dueDate,
                    Long ownerId, Integer deviceCount, Integer overdueDays, boolean superOverdue,
                    String priorityLabel, String status, LocalDate proposedOn, LocalDate expectedCompletionDate,
                    LocalDate requiredCompletionDate) {
        Alert alert(List<Owner> owners) {
            var projectKey = projectId == null ? null : new ProjectKey(projectType, projectId);
            return new Alert(category, objectType, objectId, code, title, projectKey,
                    projectName, owners, dueDate, deviceCount, overdueDays, superOverdue,
                    priorityLabel, status, proposedOn, expectedCompletionDate, requiredCompletionDate);
        }
    }
    record Alert(String category, String objectType, long objectId, String code, String title, ProjectKey projectKey,
                 String projectName, List<Owner> owners, LocalDate dueDate, Integer deviceCount,
                 Integer overdueDays, boolean superOverdue, String priorityLabel, String status,
                 LocalDate proposedOn, LocalDate expectedCompletionDate, LocalDate requiredCompletionDate) {}
    record AlertCounts(int overdue, int dueThisWeek, WarrantyCount warranty90, Integer affectedProjects) {}
    record Cockpit(Instant asOf, LocalDate businessDate, List<String> enabledSources, Metrics metrics,
                   List<Alert> priorityAlerts, List<MemberLoad> memberLoad, List<ModuleBugs> bugsByModule) {}
    record Alerts(Instant asOf, LocalDate businessDate, List<String> enabledSources, AlertCounts counts,
                  PageResult<Alert> page, List<Owner> ownerOptions) {}

    record IssueOverdue(int overdue, int superOverdue, int monthCompleted, int unresolvedCount,
                        int unresolvedOverdueCount, int openCount) {}
    record IssueOwnerOverdue(Long ownerId, String displayName, String userNo, int overdue, int superOverdue,
                             int monthCompleted, int unresolvedCount, int unresolvedOverdueCount, int openCount) {}
    record IssueOwnerOption(long userId, String displayName, String userNo, String status) {}
    record IssueDaily(LocalDate date, int overdue) {}
    record IssueDailySeries(String key, String label, List<IssueDaily> points) {}
    record IssueMonthly(String month, int count, String previousMonth, int previousCount,
                        LocalDate throughDate, LocalDate previousThroughDate) {}
    record IssueMetrics(Instant asOf, LocalDate businessDate, int superOverdueDays, int overdue, int superOverdue,
                        int monthCompleted, int unresolvedCount, int unresolvedOverdueCount, int openCount,
                        List<IssueOwnerOverdue> byOwner, List<IssueOwnerOption> ownerOptions, int missingEndDateCount,
                        List<IssueDaily> daily, List<IssueDailySeries> dailySeries, List<IssueMonthly> monthly) {}
    record RdTaskOverdue(int overdue, int superOverdue, int monthCompleted, int inProgressCount, int uncompletedCount) {}
    record RdTaskOwnerMetrics(Long ownerId, String displayName, String userNo, int overdue, int superOverdue,
                              int monthCompleted, int inProgressCount, int uncompletedCount) {}
    record RdTaskMetrics(Instant asOf, LocalDate businessDate, int superOverdueDays, int overdue, int superOverdue,
                         int monthCompleted, int inProgressCount, int uncompletedCount, List<RdTaskOwnerMetrics> byOwner,
                         List<IssueOwnerOption> ownerOptions, int missingEndDateCount, List<IssueDaily> daily,
                         List<IssueDailySeries> dailySeries, List<IssueMonthly> monthly) {}
    record PresalesOwnerMetrics(Long ownerId, String displayName, String userNo, int incompleteCount,
                                int monthCompleted, int yearCompleted) {}
    record PresalesDaily(LocalDate date, int incomplete) {}
    record PresalesDailySeries(String key, String label, List<PresalesDaily> points) {}
    record PresalesMetrics(Instant asOf, LocalDate businessDate, int total, int incomplete,
                           int monthTotal, int monthCompleted,
                           List<PresalesOwnerMetrics> byOwner, List<IssueOwnerOption> ownerOptions,
                           int missingEndDateCount, List<PresalesDailySeries> dailySeries, List<IssueMonthly> monthly) {}
}
