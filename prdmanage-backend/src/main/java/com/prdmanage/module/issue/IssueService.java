package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.issue.IssueHtml.Sanitized;
import com.prdmanage.module.issue.IssueContent.SolutionWrite;
import com.prdmanage.module.issue.IssueMapper.Stored;
import com.prdmanage.module.issue.IssueMapper.Values;
import com.prdmanage.module.issue.IssueObjectLinks.Links;
import com.prdmanage.module.rd.RdIssueTaskLinks;
import com.prdmanage.module.rd.RdProjectLocks;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.sequence.SequenceKey;
import com.prdmanage.module.system.OperationAudit;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class IssueService {
    private static final int ISSUE_NUMBER_ATTEMPTS = 5;
    private final OaIssueSourceMapper oaSources;
    private final IssueMapper issues;
    private final IssueRelations relations;
    private final IssueRules rules;
    private final IssueHtml html;
    private final IssueContent content;
    private final ObjectAccessService access;
    private final RdProjectLocks projects;
    private final RdIssueTaskLinks derivedTasks;
    private final IssueObjectLinks objectLinks;
    private final NumberSequenceService numbers;
    private final OperationAudit audit;
    private final BusinessClock clock;
    private final int superOverdueDays;
    private final TransactionTemplate writes;

    IssueService(IssueMapper issues, IssueRelations relations, IssueRules rules, IssueHtml html, IssueContent content,
                 ObjectAccessService access, RdProjectLocks projects, RdIssueTaskLinks derivedTasks,
                 IssueObjectLinks objectLinks, NumberSequenceService numbers, OperationAudit audit,
                 BusinessClock clock, TransactionTemplate tx, OaIssueSourceMapper oaSources,
                 @Value("${prdmanage.cockpit.issue-super-overdue-days}") int superOverdueDays) {
        this.oaSources = oaSources;
        this.issues = issues;
        this.relations = relations;
        this.rules = rules;
        this.html = html;
        this.content = content;
        this.access = access;
        this.projects = projects;
        this.derivedTasks = derivedTasks;
        this.objectLinks = objectLinks;
        this.numbers = numbers;
        this.audit = audit;
        this.clock = clock;
        this.superOverdueDays = superOverdueDays;
        this.writes = new TransactionTemplate(tx.getTransactionManager());
        writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Transactional(readOnly = true)
    public PageResult<Summary> list(CurrentUser actor, IssueFilter filter, String sort, int pageNum, int pageSize) {
        var query = filter.query(actor, access, clock.businessDate(), superOverdueDays);
        var items = issues.list(actor, query, IssueFilter.order(sort), IssueFilter.offset(pageNum, pageSize), pageSize);
        var owners = relations.ownersByIssues(items.stream().map(Summary::id).toList());
        var summaries = items.stream().map(item -> item.withOwners(owners.getOrDefault(item.id(), List.of()))).toList();
        return new PageResult<>(summaries, issues.count(actor, query), pageNum, pageSize);
    }

    @Transactional(readOnly = true)
    public Detail detail(CurrentUser actor, long issueId) {
        requireReadable(actor, issueId);
        return loadDetail(actor, issueId);
    }

    public Detail create(CurrentUser actor, Create input) {
        var problem = html.sanitize(input.problemHtml(), "problemHtml");
        var solution = solution(input.solutionHtml(), input.solutionImageFileIds());
        var values = rules.create(input, problem, solution == null ? null : solution.html(), rules.createWorkOrder(input));
        rules.validateDictionaries(values, null);
        for (int attempt = 1; ; attempt++) {
            var identity = defaultIdentity(actor, numbers.next(SequenceKey.ISSUE));
            try {
                return writes.execute(status ->
                        loadDetail(actor, createLocked(actor, identity, null, input, values, problem, solution,
                                OaIssueLifecycle.INITIAL, null)));
            } catch (DuplicateKeyException failure) {
                if (attempt >= ISSUE_NUMBER_ATTEMPTS || !IssueMapper.issueNumberConflict(failure)) {
                    throw failure;
                }
            }
        }
    }

    long createFromOa(CurrentUser actor, OaIdentity identity, Long customer, Create input, Sanitized problem,
                      Sanitized solution, WorkOrderFields fields, OaIssueLifecycle lifecycle, long runId) {
        var values = rules.create(input, problem, solution == null ? null : solution.html(), fields);
        return createLocked(actor, identity, customer, input, values, problem,
                solution == null ? null : new SolutionWrite(solution, null), lifecycle, lifecycle.audit(runId, null));
    }

    private OaIdentity defaultIdentity(CurrentUser actor, String number) {
        return new OaIdentity(number, actor.id(), clock.businessDate());
    }

    private long createLocked(CurrentUser actor, OaIdentity identity, Long customer, Create input, Values values,
                              Sanitized problem, SolutionWrite solution, OaIssueLifecycle lifecycle, JsonNode changeSummary) {
        Long project = input.rdProjectId();
        if (project != null) {
            projects.lockIssueProject(project).requireUsable();
            requireProjectReadable(actor, project);
        }
        objectLinks.lockIntegrationProject(actor, null, values.links().integrationProjectId());
        objectLinks.lockCatalog(actor, Links.EMPTY, values.links());
        rules.validateDictionaries(values, null);
        long id = issues.insert(identity, values, customer, lifecycle, clock.utcDateTime());
        content.bind(actor, id, problem, input.problemImageFileIds(), input.attachmentFileIds(), solution);
        audit.record(actor.id(), TargetType.ISSUE.name(), id, "CREATE", changeSummary);
        return id;
    }

    void updateFromOa(CurrentUser actor, Stored current, OaUpdate change, OaIssueLifecycle lifecycle, long runId) {
        objectLinks.lockCatalog(actor, Links.from(current), change.links());
        var problem = change.problem();
        var solution = change.solution();
        var values = new Values(IssueChecks.title(change.title()), current.type(), current.priorityItemId(),
                current.importanceItemId(), current.urgencyItemId(), current.moduleItemId(), current.rdProjectId(),
                change.links(), problem == null ? current.problemHtml() : problem.html(),
                current.reproductionSteps(), current.description(),
                solution == null ? current.solutionHtml() : solution.html(), change.fields());
        rules.validateDictionaries(values, current);
        issues.update(current, values, change.identity(), change.customer(), lifecycle, clock.utcDateTime());
        content.bind(actor, current.id(), problem, null, null, solution == null ? null : new SolutionWrite(solution, null));
        audit.record(actor.id(), TargetType.ISSUE.name(), current.id(), "OA_UPDATE", lifecycle.audit(runId, current));
    }

    void updateFrozenFromOa(CurrentUser actor, Stored current, String number, LocalDate expectedCompletionDate,
                            OaIssueLifecycle lifecycle, long runId) {
        issues.updateFrozen(current, number, expectedCompletionDate, lifecycle, clock.utcDateTime());
        audit.record(actor.id(), TargetType.ISSUE.name(), current.id(), "OA_UPDATE", lifecycle.audit(runId, current));
    }

    record OaUpdate(OaIdentity identity, String title, Sanitized problem, Sanitized solution, Long customer,
                    Links links, WorkOrderFields fields) {
    }

    public Detail update(CurrentUser actor, long issueId, Update input) {
        requireReadable(actor, issueId);
        var previous = issues.read(issueId, false).orElseThrow(IssueChecks::notFound);
        IssueChecks.requireVersion(input.version(), previous.version());
        rules.requireEditable(previous, input);
        if (IssueRules.terminal(previous.status())) {
            return writes.execute(status -> updateLifecycleOnly(actor, locked(issueId, input.version()), input));
        }
        Long desired = IssueChecks.optionalId(input.rdProjectId(), previous.rdProjectId(), "rdProjectId");
        Links links = Links.from(previous).edit(input);
        Sanitized problem = !IssueChecks.present(input.problemHtml()) ? null :
                html.sanitize(IssueChecks.text(input.problemHtml(), null, "problemHtml"), "problemHtml");
        var solution = solution(input.solutionHtml(), input.solutionImageFileIds());
        return writes.execute(status -> updateLocked(actor, previous, desired, links, input, problem, solution));
    }

    public Summary updatePriority(CurrentUser actor, long issueId, PriorityUpdate input) {
        requireReadable(actor, issueId);
        return writes.execute(status -> {
            var before = locked(issueId, input.version());
            requireReadable(actor, issueId);
            Long priority = rules.editedPriority(before, input.priorityItemId());
            if (!Objects.equals(before.priorityItemId(), priority)) {
                issues.updatePriority(before, priority, clock.utcDateTime());
                var changes = JsonNodeFactory.instance.objectNode()
                        .put("priorityItemIdBefore", Objects.toString(before.priorityItemId(), null))
                        .put("priorityItemIdAfter", Objects.toString(priority, null));
                audit.record(actor.id(), TargetType.ISSUE.name(), issueId, "UPDATE_PRIORITY", changes);
            }
            var summary = issues.summary(actor, issueId).orElseThrow(IssueChecks::notFound);
            return summary.withOwners(relations.ownersByIssues(List.of(issueId)).getOrDefault(issueId, List.of()));
        });
    }

    private SolutionWrite solution(JsonNode raw, List<Long> declared) {
        if (IssueChecks.present(raw)) {
            return new SolutionWrite(html.optionalSanitize(IssueChecks.text(raw, null, "solutionHtml"), "solutionHtml"), declared);
        }
        if (declared != null && !declared.isEmpty()) {
            throw IssueChecks.field("solutionImageFileIds", "请同时提交包含图片引用的解决方案");
        }
        return null;
    }

    private Detail updateLocked(CurrentUser actor, Stored previous, Long desired, Links links,
                                Update input, Sanitized problem, SolutionWrite solution) {
        boolean changingProject = !Objects.equals(previous.rdProjectId(), desired);
        if (changingProject) {
            lockProjectChange(actor, previous.rdProjectId(), desired);
        }
        var beforeLinks = Links.from(previous);
        objectLinks.lockIntegrationProject(actor, beforeLinks.integrationProjectId(), links.integrationProjectId());
        var current = locked(previous.id(), input.version());
        if (!Objects.equals(current.rdProjectId(), previous.rdProjectId()) || !Links.from(current).equals(beforeLinks)) {
            throw IssueChecks.versionConflict();
        }
        if (changingProject) {
            var conflicts = derivedTasks.lockDerivedTaskNumbers(current.id());
            if (!conflicts.isEmpty()) {
                throw IssueChecks.dependency(conflicts);
            }
        }
        objectLinks.lockCatalog(actor, beforeLinks, links);
        var target = rules.requireEditable(current, input);
        var values = rules.edit(current, input, problem, solution == null ? current.solutionHtml() : solution.html(), desired, links);
        rules.validateDictionaries(values, current);
        var now = clock.utcDateTime();
        var edits = lifecycle(actor, current, input, target, now);
        issues.update(current, values, edits, now);
        boolean confirmType = current.type() != values.type() || Boolean.TRUE.equals(input.confirmOaType());
        var beforeProduct = OaIssueSourceMapper.Product.current(current);
        var afterProduct = new OaIssueSourceMapper.Product(links.productId(), links.deviceModelId(), links.softwareProductId());
        oaSources.afterEdit(current.id(), confirmType, beforeProduct, afterProduct);
        content.bind(actor, current.id(), problem, input.problemImageFileIds(), input.attachmentFileIds(), solution);
        recordEdit(actor, current, edits, now);
        return loadDetail(actor, current.id());
    }

    private Detail updateLifecycleOnly(CurrentUser actor, Stored current, Update input) {
        var target = rules.requireEditable(current, input);
        var now = clock.utcDateTime();
        var edits = lifecycle(actor, current, input, target, now);
        issues.updateLifecycle(current, edits, now);
        if (actor.systemAdmin() && current.status() == Status.CLOSED && target != Status.CLOSED && current.hasOaSource()) {
            oaSources.clearHistoricalClosed(current.id());
        }
        recordEdit(actor, current, edits, now);
        return loadDetail(actor, current.id());
    }

    private IssueLifecycleEdits lifecycle(CurrentUser actor, Stored current, Update input, Status target, LocalDateTime now) {
        String field = "actualCompletionDate";
        var date = IssueRules.businessDate(input.actualCompletionDate(), current.actualCompletionDate(), field, false);
        if (IssueRules.terminal(current.status()) && !IssueRules.terminal(target)
                && IssueChecks.present(input.actualCompletionDate()) && date != null) {
            throw IssueChecks.field(field, "重新打开工单时请清空实际完成日期");
        }
        var closedDate = IssueRules.closedDate(input.closedOn(), target);
        boolean ownersChanged = editParticipants(current, input.participants(), target);
        var businessDate = now.atOffset(ZoneOffset.UTC).atZoneSameInstant(BusinessClock.BUSINESS_ZONE).toLocalDate();
        var closure = IssueLifecycleEdits.editClosure(current, target, IssueChecks.present(input.closedOn()),
                closedDate, actor.id(), businessDate);
        return IssueLifecycleEdits.change(current, target, date, ownersChanged, actor.id(), businessDate, now, closure);
    }

    private boolean editParticipants(Stored current, List<ParticipantWrite> requested, Status target) {
        boolean changing = target != current.status();
        if (changing && target == Status.UNASSIGNED) {
            relations.clearOwners(current.id());
            oaSources.confirmOwners(current.id());
            return true;
        }
        boolean assigning = changing && target == Status.IN_PROGRESS;
        if (requested == null && !assigning) return false;
        var existing = relations.participants(current.id()).stream()
                .map(person -> new ParticipantWrite(person.role(), person.userId())).toList();
        var desired = requested == null ? existing : requested;
        if (requested != null && IssueRules.terminal(current.status())) {
            desired = new ArrayList<>(requested);
            existing.stream().filter(person -> person.role() != Role.OWNER).forEach(desired::add);
        }
        boolean ownersChanged = !owners(existing).equals(owners(desired));
        relations.replaceParticipants(current.id(), desired, assigning);
        if (ownersChanged || (assigning && current.status() == Status.UNASSIGNED)) {
            oaSources.confirmOwners(current.id());
        }
        return ownersChanged;
    }

    private static Set<ParticipantWrite> owners(List<ParticipantWrite> participants) {
        return participants.stream().filter(person -> person.role() == Role.OWNER).collect(Collectors.toSet());
    }

    private void recordEdit(CurrentUser actor, Stored current, IssueLifecycleEdits edits, LocalDateTime now) {
        if (edits.statusChanged(current)) {
            relations.log(current, edits.status(), TransitionAction.EDIT_STATUS, actor.id(), now);
        }
        audit.record(actor.id(), TargetType.ISSUE.name(), current.id(), "UPDATE", edits.audit(current));
    }

    private void lockProjectChange(CurrentUser actor, Long previous, Long desired) {
        var ids = new TreeSet<Long>();
        if (previous != null) {
            ids.add(previous);
        }
        if (desired != null) {
            ids.add(desired);
        }
        var lockedProjects = projects.lockIssueProjects(ids);
        if (desired != null) {
            lockedProjects.get(desired).requireUsable();
            requireProjectReadable(actor, desired);
        }
    }

    private void requireProjectReadable(CurrentUser actor, long projectId) {
        access.requireReadable(actor, new ObjectKey(TargetType.RD_PROJECT, projectId));
    }

    void requireReadable(CurrentUser actor, long issueId) {
        access.requireReadable(actor, new ObjectKey(TargetType.ISSUE, issueId));
    }

    Stored locked(long issueId, long version) {
        var stored = issues.read(issueId, true).orElseThrow(IssueChecks::notFound);
        IssueChecks.requireVersion(version, stored.version());
        return stored;
    }

    Detail loadDetail(CurrentUser actor, long issueId) {
        var summary = issues.summary(actor, issueId).orElseThrow(IssueChecks::notFound);
        var extra = issues.extra(issueId);
        var fields = extra.workOrderFields();
        var participants = relations.participants(issueId);
        var owners = participants.stream().filter(person -> person.role() == Role.OWNER)
                .map(person -> new OwnerRef(person.userId(), person.displayName())).toList();
        return new Detail(summary.withOwners(owners), extra.problemHtml(), extra.solutionHtml(), extra.reproductionSteps(),
                extra.description(), extra.assignedBy(), extra.assignerName(), extra.assignedAt(),
                extra.resolvedBy(), extra.resolverName(), extra.resolvedOn(), extra.resolvedAt(),
                extra.closedBy(), extra.closerName(), participants,
                relations.attachments(issueId), relations.transitions(issueId), extra.hasOaSource(),
                fields.customIntegrationType(), fields.oaTaskType(), fields.codeOrStructureChange(), fields.operationsSelfHandling());
    }
}
