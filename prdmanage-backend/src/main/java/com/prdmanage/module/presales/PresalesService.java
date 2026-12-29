package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.*;
import static com.prdmanage.module.presales.PresalesTypes.Status.*;
import static com.prdmanage.module.presales.PresalesTypes.TransitionAction.EDIT_STATUS;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.OaSourcePolicy;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.issue.IssueObjectLinks;
import com.prdmanage.module.issue.IssueObjectLinks.Links;
import com.prdmanage.module.presales.PresalesContent.Edits;
import com.prdmanage.module.presales.PresalesMapper.Stored;
import com.prdmanage.module.presales.PresalesMapper.Values;
import com.prdmanage.module.presales.PresalesRules.Draft;
import com.prdmanage.module.rd.RdProjectLocks;
import com.prdmanage.module.system.OperationAudit;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class PresalesService {
    private static final TargetType TYPE = TargetType.PRESALES_SUPPORT;
    private final PresalesMapper supports;
    private final PresalesRelations relations;
    private final PresalesContent content;
    private final PresalesRules rules;
    private final ObjectAccessService access;
    private final IssueObjectLinks objectLinks;
    private final RdProjectLocks rdProjects;
    private final OperationAudit audit;
    private final BusinessClock clock;
    private final TransactionTemplate writes;
    private final ObjectProvider<PresalesSourceHook> source;
    private final int superOverdueDays;

    PresalesService(PresalesMapper supports, PresalesRelations relations, PresalesContent content, PresalesRules rules,
                    ObjectAccessService access, IssueObjectLinks objectLinks, RdProjectLocks rdProjects,
                    OperationAudit audit, BusinessClock clock,
                    TransactionTemplate transaction, ObjectProvider<PresalesSourceHook> source,
                    @Value("${prdmanage.cockpit.issue-super-overdue-days}") int superOverdueDays) {
        this.supports = supports;
        this.relations = relations;
        this.content = content;
        this.rules = rules;
        this.access = access;
        this.objectLinks = objectLinks;
        this.rdProjects = rdProjects;
        this.audit = audit;
        this.clock = clock;
        this.writes = new TransactionTemplate(transaction.getTransactionManager());
        this.writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.source = source;
        this.superOverdueDays = superOverdueDays;
    }

    @Transactional(readOnly = true)
    public PageResult<Summary> list(CurrentUser actor, PresalesFilter filter, String sort, int pageNum, int pageSize) {
        var query = filter.query(actor, access, clock.businessDate(), superOverdueDays);
        long offset = PresalesFilter.offset(pageNum, pageSize);
        var rows = supports.list(actor, query, PresalesFilter.order(sort), offset, pageSize);
        var owners = relations.ownersBySupports(rows.stream().map(Summary::id).toList());
        return new PageResult<>(rows.stream().map(row -> row.withOwners(owners.getOrDefault(row.id(), List.of()))).toList(),
                supports.count(actor, query), pageNum, pageSize);
    }

    @Transactional(readOnly = true)
    public Detail detail(CurrentUser actor, long id) {
        requireReadable(actor, id);
        return loadDetail(actor, id);
    }

    public Detail create(CurrentUser actor, Create input) {
        return create(actor, input, Workflow.SER01);
    }

    Detail create(CurrentUser actor, Create input, Workflow workflow) {
        throw OaSourcePolicy.readOnly();
    }

    public Detail update(CurrentUser actor, long id, Update input) {
        requireReadable(actor, id);
        var prior = supports.read(id, false).orElseThrow(PresalesRules::notFound);
        supports.requireManual(id);
        requireVersion(input.version(), prior);
        if (input.expectedCompletionDate() != null) {
            PresalesRules.requireEditableExpectedDate(Workflow.parse(supports.workflowType(id)));
        }
        var draft = rules.edit(actor, prior, input);
        var rich = content.update(input);
        return writes.execute(status -> updateLocked(actor, prior, input, draft, rich));
    }

    private Detail updateLocked(CurrentUser actor, Stored prior, Update input, Draft draft, Edits rich) {
        lockProjects(actor, prior.rdProjectId(), draft.rdProjectId());
        objectLinks.lockIntegrationProject(actor, prior.integrationProjectId(), draft.links().integrationProjectId());
        var before = locked(actor, prior.id(), input.version());
        var target = PresalesRules.editStatus(before, input);
        var actualDate = PresalesRules.editActualDate(before, input, target);
        var moment = now();
        objectLinks.lockCatalog(actor, before.links(), draft.links());
        rules.validate(draft, before);
        var previousOwners = relations.owners(before.id());
        editParticipants(before, target, input.participants(), moment.utc());
        boolean ownersChanged = !previousOwners.equals(relations.owners(before.id()));
        var edits = PresalesLifecycleEdits.change(before, target, actualDate, ownersChanged, actor.id(), moment.date(), moment.utc());
        supports.update(before, draft.values(before.supportNo(), before.customerId(), rich, before), edits, moment.utc());
        if (input.proposedBy() != null && !input.proposedBy().isNull()
                && input.proposedBy().asLong() > 0) supports.confirmProposer(before.id());
        content.bind(actor, before.id(), rich);
        recordManual(actor, before, edits, EDIT_STATUS, null, moment.utc(), ownersChanged);
        return loadDetail(actor, before.id());
    }

    private void editParticipants(Stored before, Status target, List<ParticipantWrite> requested, LocalDateTime now) {
        if (target == UNASSIGNED) {
            if (before.status() != UNASSIGNED) relations.clearParticipants(before.id());
            return;
        }
        boolean requireOwner = target == IN_PROGRESS && (before.status() != IN_PROGRESS || requested != null);
        if (requested != null || requireOwner) relations.replaceParticipants(before.id(), requested, requireOwner, now);
    }

    private void lockProjects(CurrentUser actor, Long before, Long after) {
        if (Objects.equals(before, after)) return;
        for (Long id : Stream.of(before, after).filter(Objects::nonNull).sorted().toList()) {
            var project = rdProjects.lockIssueProject(id);
            if (id.equals(after)) {
                project.requireUsable();
                access.requireReadable(actor, new ObjectKey(TargetType.RD_PROJECT, id));
            }
        }
    }

    void recordManual(CurrentUser actor, Stored before, PresalesLifecycleEdits edits, TransitionAction action,
                      String reason, LocalDateTime now, boolean ownersChanged) {
        if (before.status() != edits.status()) {
            relations.log(before, edits.status(), action, actor.id(), reason, now);
        }
        String operation = action == EDIT_STATUS && before.status() == edits.status() ? "UPDATE" : action.name();
        audit.record(actor.id(), TYPE.name(), before.id(), operation, edits.audit(before));
        boolean adminReopened = action == EDIT_STATUS && actor.systemAdmin() && before.status() == CLOSED && edits.status() != CLOSED;
        source.ifAvailable(hook -> hook.afterManualChange(supports.read(before.id(), false)
                .orElseThrow(PresalesRules::notFound), relations.owners(before.id()), ownersChanged, adminReopened));
    }

    Moment now() {
        var stamp = clock.now();
        return new Moment(LocalDate.ofInstant(stamp, BusinessClock.BUSINESS_ZONE),
                LocalDateTime.ofInstant(stamp, ZoneOffset.UTC));
    }

    void requireReadable(CurrentUser actor, long id) {
        access.requireReadable(actor, new ObjectKey(TYPE, id));
    }

    Stored locked(CurrentUser actor, long id, long version) {
        var before = supports.read(id, true).orElseThrow(PresalesRules::notFound);
        requireReadable(actor, id);
        supports.requireManual(id);
        requireVersion(version, before);
        return before;
    }

    private static void requireVersion(long version, Stored before) {
        if (before.version() != version) throw PresalesRules.versionConflict();
    }

    Detail loadDetail(CurrentUser actor, long id) {
        var participants = relations.participants(id);
        var owners = participants.stream().filter(person -> person.role() == Role.OWNER)
                .map(person -> new OwnerRef(person.userId(), person.displayName())).toList();
        var summary = supports.summary(actor, id).withOwners(owners);
        var row = supports.read(id, false).orElseThrow(PresalesRules::notFound);
        var extra = supports.extra(id);
        return new Detail(summary, row.requirementHtml(), row.solutionHtml(), row.reportHtml(), row.description(),
                row.customerId(), row.assignedBy(), extra.assignerName(), row.assignedOn(), row.assignedAt(),
                row.resolvedBy(), extra.resolverName(), row.resolvedOn(), row.resolvedAt(),
                row.closedBy(), extra.closerName(), row.closedOn(), participants, relations.attachments(id),
                relations.transitions(id));
    }

    long createFromOa(Workflow workflow, CurrentUser actor, OaWrite input, long runId) {
        var now = clock.utcDateTime();
        long id = supports.insert(workflow, oaValues(null, input),
                PresalesLifecycleEdits.fromOa(null, input.status(), input.actualCompletionDate()), now);
        relations.replaceOaOwners(id, List.of(), input.owners(), now);
        audit.record(actor.id(), TYPE.name(), id, "CREATE",
                JsonNodeFactory.instance.objectNode().put("oaRunId", Long.toString(runId)).put("status", input.status().name())
                        .put("expectedCompletionDateAfter", Objects.toString(input.expectedCompletionDate(), null)));
        return id;
    }

    boolean updateFromOa(CurrentUser actor, Stored before, OaWrite input, long runId) {
        var current = before.values();
        var desired = oaValues(before, input);
        boolean valuesChanged = !current.equals(desired);
        var owners = relations.owners(before.id());
        boolean ownersChanged = input.owners() != null && !owners.equals(input.owners().stream().distinct().sorted().toList());
        var edits = PresalesLifecycleEdits.fromOa(before, input.status(), input.actualCompletionDate());
        if (!valuesChanged && !ownersChanged && edits.audit(before) == null) return false;
        var now = clock.utcDateTime();
        if (valuesChanged) {
            supports.update(before, desired, edits, now);
            content.unbindOaReplacedImages(actor, before.id(), before, input);
        } else {
            supports.updateLifecycle(before, edits, now);
        }
        if (ownersChanged) relations.replaceOaOwners(before.id(), owners, input.owners(), now);
        recordOa(actor, before, edits, now, runId, input.expectedCompletionDate());
        return true;
    }

    private void recordOa(CurrentUser actor, Stored before, PresalesLifecycleEdits edits, LocalDateTime now, long runId, LocalDate expected) {
        var diff = edits.audit(before);
        if (before.status() != edits.status()) {
            relations.log(before, edits.status(), TransitionAction.OA_UPDATE, actor.id(), null, now);
        }
        if (diff == null) diff = JsonNodeFactory.instance.objectNode();
        diff.put("oaRunId", Long.toString(runId));
        if (!Objects.equals(before.expectedCompletionDate(), expected)) {
            diff.put("expectedCompletionDateBefore", Objects.toString(before.expectedCompletionDate(), null));
            diff.put("expectedCompletionDateAfter", Objects.toString(expected, null));
        }
        audit.record(actor.id(), TYPE.name(), before.id(), "OA_UPDATE", diff);
    }

    boolean updateFrozenFromOa(CurrentUser actor, Stored before, OaWrite input, long runId) {
        return updateFromOa(actor, before, new OaWrite(input.supportNo(), before.title(), input.status(),
                before.integrationProjectId(), before.customerId(), before.proposedBy(), before.proposedOn(),
                before.requirementHtml(), before.solutionHtml(), before.reportHtml(), input.actualCompletionDate(),
                input.owners(), input.expectedCompletionDate()), runId);
    }

    private static Values oaValues(Stored before, OaWrite write) {
        var links = before == null ? Links.EMPTY : before.links();
        var result = new Links(write.integrationProjectId(), links.productId(), links.deviceModelId(), links.softwareProductId());
        return new Values(write.supportNo(), write.title(), before == null ? null : before.importanceItemId(),
                before == null ? null : before.urgencyItemId(), before == null ? null : before.rdProjectId(),
                result, write.customerId(), write.proposedBy(), write.proposedOn(),
                write.requirementHtml() == null ? "" : write.requirementHtml(), write.solutionHtml(), write.reportHtml(),
                before == null ? null : before.description(), before == null ? null : before.requiredCompletionDate(),
                write.expectedCompletionDate());
    }

    record Moment(LocalDate date, LocalDateTime utc) {}
}
