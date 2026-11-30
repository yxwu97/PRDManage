package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.*;
import static com.prdmanage.module.presales.PresalesTypes.Status.*;
import static com.prdmanage.module.presales.PresalesTypes.TransitionAction.EDIT_STATUS;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.issue.IssueObjectLinks;
import com.prdmanage.module.issue.IssueObjectLinks.Links;
import com.prdmanage.module.presales.PresalesContent.Edits;
import com.prdmanage.module.presales.PresalesMapper.Stored;
import com.prdmanage.module.presales.PresalesMapper.Values;
import com.prdmanage.module.presales.PresalesRules.Draft;
import com.prdmanage.module.rd.RdProjectLocks;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.sequence.SequenceKey;
import com.prdmanage.module.system.OperationAudit;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class PresalesService {
    private static final TargetType TYPE = TargetType.PRESALES_SUPPORT;
    private static final int NUMBER_ATTEMPTS = 5;
    private final PresalesMapper supports;
    private final PresalesRelations relations;
    private final PresalesContent content;
    private final PresalesRules rules;
    private final ObjectAccessService access;
    private final IssueObjectLinks objectLinks;
    private final RdProjectLocks rdProjects;
    private final NumberSequenceService numbers;
    private final OperationAudit audit;
    private final BusinessClock clock;
    private final TransactionTemplate writes;
    private final ObjectProvider<PresalesSourceHook> source;
    private final int superOverdueDays;

    PresalesService(PresalesMapper supports, PresalesRelations relations, PresalesContent content, PresalesRules rules,
                    ObjectAccessService access, IssueObjectLinks objectLinks, RdProjectLocks rdProjects,
                    NumberSequenceService numbers, OperationAudit audit, BusinessClock clock,
                    TransactionTemplate transaction, ObjectProvider<PresalesSourceHook> source,
                    @Value("${prdmanage.cockpit.issue-super-overdue-days}") int superOverdueDays) {
        this.supports = supports;
        this.relations = relations;
        this.content = content;
        this.rules = rules;
        this.access = access;
        this.objectLinks = objectLinks;
        this.rdProjects = rdProjects;
        this.numbers = numbers;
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
        var moment = now();
        var draft = rules.create(actor, input, moment.date());
        var rich = content.create(input);
        for (int attempt = 1; ; attempt++) {
            String number = numbers.next(SequenceKey.PRESALES_SUPPORT);
            try {
                return writes.execute(status -> createLocked(actor, draft, rich, number, moment));
            } catch (DuplicateKeyException failure) {
                if (!PresalesMapper.numberConflict(failure)) throw failure;
                if (attempt >= NUMBER_ATTEMPTS) {
                    throw new ApiException(HttpStatus.CONFLICT, "SUPPORT_NO_CONFLICT", "售前支持编号已被占用");
                }
            }
        }
    }

    private Detail createLocked(CurrentUser actor, Draft draft, Edits rich, String number, Moment moment) {
        lockProjects(actor, null, draft.rdProjectId());
        objectLinks.lockIntegrationProject(actor, null, draft.links().integrationProjectId());
        objectLinks.lockCatalog(actor, Links.EMPTY, draft.links());
        rules.validate(draft, null);
        long id = supports.insert(draft.values(number, null, rich, null), PresalesLifecycleEdits.INITIAL, moment.utc());
        content.bind(actor, id, rich);
        audit.record(actor.id(), TYPE.name(), id, "CREATE");
        return loadDetail(actor, id);
    }

    public Detail update(CurrentUser actor, long id, Update input) {
        requireReadable(actor, id);
        var prior = supports.read(id, false).orElseThrow(PresalesRules::notFound);
        requireVersion(input.version(), prior);
        var draft = rules.edit(actor, prior, input);
        var rich = content.update(input);
        return writes.execute(status -> updateLocked(actor, prior, input, draft, rich));
    }

    private Detail updateLocked(CurrentUser actor, Stored prior, Update input, Draft draft, Edits rich) {
        lockProjects(actor, prior.rdProjectId(), draft.rdProjectId());
        objectLinks.lockIntegrationProject(actor, prior.integrationProjectId(), draft.links().integrationProjectId());
        var before = locked(prior.id(), input.version());
        requireReadable(actor, before.id());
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

    Stored locked(long id, long version) {
        var before = supports.read(id, true).orElseThrow(PresalesRules::notFound);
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
                relations.transitions(id), extra.hasOaSource());
    }

    long createFromOa(CurrentUser actor, OaWrite input, long runId) {
        var now = clock.utcDateTime();
        long id = supports.insert(oaValues(null, input),
                PresalesLifecycleEdits.fromOa(null, input.status(), input.actualCompletionDate()), now);
        relations.replaceOaOwners(id, List.of(), input.owners(), now);
        audit.record(actor.id(), TYPE.name(), id, "CREATE",
                JsonNodeFactory.instance.objectNode().put("oaRunId", Long.toString(runId)).put("status", input.status().name()));
        return id;
    }

    void updateFromOa(CurrentUser actor, Stored before, OaWrite input, long runId) {
        var current = before.values();
        var desired = oaValues(before, input);
        boolean valuesChanged = !current.equals(desired);
        var owners = relations.owners(before.id());
        boolean ownersChanged = input.owners() != null && !owners.equals(input.owners().stream().distinct().sorted().toList());
        var edits = PresalesLifecycleEdits.fromOa(before, input.status(), input.actualCompletionDate());
        if (!valuesChanged && !ownersChanged && edits.audit(before) == null) return;
        var now = clock.utcDateTime();
        if (valuesChanged) {
            supports.update(before, desired, edits, now);
            content.unbindOaReplacedImages(actor, before.id(), before, input);
        } else {
            supports.updateLifecycle(before, edits, now);
        }
        if (ownersChanged) relations.replaceOaOwners(before.id(), owners, input.owners(), now);
        recordOa(actor, before, edits, now, runId);
    }

    private void recordOa(CurrentUser actor, Stored before, PresalesLifecycleEdits edits, LocalDateTime now, long runId) {
        var diff = edits.audit(before);
        if (before.status() != edits.status()) {
            relations.log(before, edits.status(), TransitionAction.OA_UPDATE, actor.id(), null, now);
        }
        if (diff == null) diff = JsonNodeFactory.instance.objectNode();
        diff.put("oaRunId", Long.toString(runId));
        audit.record(actor.id(), TYPE.name(), before.id(), "OA_UPDATE", diff);
    }

    void updateFrozenFromOa(CurrentUser actor, Stored before, OaWrite input, long runId) {
        updateFromOa(actor, before, new OaWrite(input.supportNo(), before.title(), input.status(),
                before.integrationProjectId(), before.customerId(), before.proposedBy(), before.proposedOn(),
                before.requirementHtml(), before.solutionHtml(), before.reportHtml(), input.actualCompletionDate(),
                input.owners()), runId);
    }

    private static Values oaValues(Stored before, OaWrite write) {
        var links = before == null ? Links.EMPTY : before.links();
        var result = new Links(write.integrationProjectId(), links.productId(), links.deviceModelId(), links.softwareProductId());
        return new Values(write.supportNo(), write.title(), before == null ? null : before.importanceItemId(),
                before == null ? null : before.urgencyItemId(), before == null ? null : before.rdProjectId(),
                result, write.customerId(), write.proposedBy(), write.proposedOn(),
                write.requirementHtml() == null ? "" : write.requirementHtml(), write.solutionHtml(), write.reportHtml(),
                before == null ? null : before.description(), before == null ? null : before.requiredCompletionDate(),
                before == null ? null : before.expectedCompletionDate());
    }

    record Moment(LocalDate date, LocalDateTime utc) {}
}
