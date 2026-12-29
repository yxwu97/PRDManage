package com.prdmanage.module.presales;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.OaExpectedDate;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.issue.OaIssueReferences;
import com.prdmanage.module.issue.OaIssueReferences.Cache;
import com.prdmanage.module.issue.OaIssueReferences.Choice;
import com.prdmanage.module.issue.OaIssueReferences.Reservations;
import com.prdmanage.module.issue.OaIssueReferences.Resolved;
import com.prdmanage.module.issue.OaWorkflowClient;
import com.prdmanage.module.presales.OaPresalesBatch.Item;
import com.prdmanage.module.presales.OaPresalesSourceMapper.Applied;
import com.prdmanage.module.presales.OaPresalesSourceMapper.Mapping;
import com.prdmanage.module.presales.OaPresalesSourceMapper.Source;
import com.prdmanage.module.presales.PresalesMapper.Stored;
import com.prdmanage.module.presales.PresalesTypes.OaWrite;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

@Component
class OaPresalesMerge {
    private final OaIssueReferences references;
    private final OaPresalesCustomers customers;
    private final BusinessClock clock;

    OaPresalesMerge(OaIssueReferences references, OaPresalesCustomers customers, BusinessClock clock) {
        this.references = references;
        this.customers = customers;
        this.clock = clock;
    }

    Prepared reserve(Cache cache, Item item, Stored before, Source source, OaWorkflowClient.Token token) {
        var name = item.projectName();
        var choice = references.project(cache, name.value(), name.invalid());
        var projects = projectWritable(before, source) ? references.reserve(List.of(choice), token) : Reservations.EMPTY;
        String original = name.value() == null ? "" : OaPresalesCustomers.original(item.values("KEHMC").first());
        String customerNumber = customerWritable(before, source) ? customers.reserve(original) : null;
        return new Prepared(projects, original, customerNumber);
    }

    ProjectEdit project(CurrentUser actor, Cache cache, Item item, Stored before, Source source, Prepared prepared) {
        var name = item.projectName();
        var choice = references.project(cache, name.value(), name.invalid());
        Long current = before == null ? null : before.integrationProjectId();
        Long prior = source == null ? null : source.mapping().projectId();
        boolean apply = name.value() != null && projectWritable(before, source);
        Resolved result = references.project(actor, cache, current, choice, apply, prepared.projects());
        var field = new Field<>(result.id(), apply && !result.pending() ? result.id() : prior);
        boolean conflict = name.invalid() || !apply && name.value() != null && !Objects.equals(current, choice.id());
        return new ProjectEdit(field, result.pending(), conflict);
    }

    Change merge(CurrentUser actor, Cache cache, Item item, Stored before, Source source, ProjectEdit project,
                 List<Long> beforeOwners, Prepared prepared, String number, OaExpectedDate decision) {
        var applied = source == null ? Applied.EMPTY : source.applied();
        var oldMap = source == null ? Mapping.EMPTY : source.mapping();
        var body = item.requirement();
        var title = Field.sync(before == null ? null : before.title(), applied.title(), body.title(), true);
        var requirement = Field.sync(before == null ? null : before.requirementHtml(), applied.requirementHtml(), body.html(), true);
        var solution = item.rich("YIJIAN_RWFZR");
        var solved = Field.sync(before == null ? null : before.solutionHtml(), applied.solutionHtml(), solution.value(), !solution.invalid());
        var report = item.rich("BAOGAO1");
        var reported = Field.sync(before == null ? null : before.reportHtml(), applied.reportHtml(), report.value(), !report.invalid());
        boolean corrected = source != null && oldMap.missingApplicant() && !source.missingProposer();
        var people = people(actor, cache, item, before, oldMap, beforeOwners, corrected);
        var expected = decision != null ? new Field<>(decision.date(), decision.date())
                : Field.sync(before == null ? null : before.expectedCompletionDate(), oldMap.expectedDate(),
                item.expectedDate().value(), item.expectedDate().value() != null);
        boolean missing = people.missing() && (before == null || source.missingProposer());
        var proposedDate = item.date("SHENQRQ");
        var proposedOn = Field.sync(before == null ? null : before.proposedOn(), oldMap.proposedOn(),
                proposedDate.value() == null ? clock.businessDate() : proposedDate.value(),
                item.legacy() || proposedDate.value() != null);
        var customer = customer(before, source, prepared);
        var lifecycle = OaPresalesLifecycle.evaluate(item, before, people.resolvedOwners());
        var write = new OaWrite(number, title.value(), lifecycle.status(), project.field().value(), customer.value(),
                people.applicant().value(), proposedOn.value(), requirement.value(), solved.value(), reported.value(),
                lifecycle.actualCompletionDate(), people.owners().value(), expected.value());
        var nextApplied = new Applied(title.applied(), requirement.applied(), solved.applied(), reported.applied(), customer.applied());
        var mapping = new Mapping(people.applicant().applied(), proposedOn.applied(), project.field().applied(),
                people.owners().applied(), oldMap.ownersConfirmed(), null, oldMap.historicalClosed(),
                expected.applied(), corrected || missing, decision == null ? null : decision.state());
        boolean customerPending = item.workflow() != PresalesTypes.Workflow.COM04 && (source != null && source.customerConfirmed() ? source.pendingCustomer()
                : customer.value() == null || project.pending() || project.field().value() == null);
        boolean invalid = !item.legacy() && expected.diverged() || item.expectedDate().invalid() || item.differentRows() || !item.danh().equals(number) || proposedDate.value() == null
                || solution.invalid() || report.invalid() || people.conflict() || project.conflict() || lifecycle.conflict();
        boolean manual = title.diverged() || requirement.diverged() || solved.diverged() || reported.diverged()
                || customer.diverged() || project.field().diverged() || proposedOn.diverged()
                || people.applicant().diverged() || people.owners().diverged();
        return new Change(write, nextApplied, mapping, customerPending, invalid || manual, missing);
    }

    Change frozen(Item item, Stored before, Source source, List<Long> owners, String number, OaExpectedDate decision) {
        var prior = source.mapping();
        var mapping = decision == null ? prior.withoutReview()
                : new Mapping(prior.proposedBy(), prior.proposedOn(), prior.projectId(), prior.ownerIds(),
                        prior.ownersConfirmed(), null, prior.historicalClosed(), decision.date(),
                        prior.missingApplicant(), decision.state());
        var lifecycle = OaPresalesLifecycle.historical(item, before);
        var write = new OaWrite(number, before.title(), lifecycle.status(), before.integrationProjectId(),
                before.customerId(), before.proposedBy(), before.proposedOn(), before.requirementHtml(), before.solutionHtml(),
                before.reportHtml(), lifecycle.actualCompletionDate(), owners,
                decision == null ? before.expectedCompletionDate() : decision.date());
        boolean conflict = lifecycle.conflict() || item.differentRows() || !item.danh().equals(number)
                || source.pendingConflict() || decision != null && item.expectedDate().invalid();
        return new Change(write, source.applied(), mapping, source.pendingCustomer(), conflict, source.missingProposer());
    }

    private Field<Long> customer(Stored before, Source source, Prepared prepared) {
        Long current = before == null ? null : before.customerId();
        Long prior = source == null ? null : source.applied().customerId();
        if (!customerWritable(before, source) || prepared.originalCustomer().isEmpty()) return new Field<>(current, prior);
        Long chosen = customers.ensure(prepared.originalCustomer(), prepared.customerNumber());
        return new Field<>(chosen, chosen);
    }

    private PersonEdit people(CurrentUser actor, Cache cache, Item item, Stored before, Mapping previous,
                              List<Long> beforeOwners, boolean corrected) {
        var ownerInput = item.owners();
        var applicantName = item.applicant();
        Choice applicant = applicantName.value() == null ? null : references.person(cache, applicantName.value());
        List<Choice> choices = ownerInput.names().stream().map(name -> references.person(cache, name)).toList();
        boolean applyApplicant = !corrected && (before == null || Objects.equals(before.proposedBy(), previous.proposedBy()));
        boolean applyOwners = !previous.ownersConfirmed() && beforeOwners.equals(previous.ownerIds());
        var locking = new ArrayList<Choice>();
        if (applicant != null && applyApplicant) locking.add(applicant);
        if (applyOwners) locking.addAll(choices);
        var lookup = references.people(actor, cache, locking);
        var proposed = applicant == null ? new Resolved(null, true) : resolve(lookup, applicant, applyApplicant);
        Long applicantId = proposed.id() == null ? before == null ? actor.id() : before.proposedBy() : proposed.id();
        var applicantField = Field.sync(before == null ? null : before.proposedBy(), previous.proposedBy(), applicantId, applyApplicant);
        var owners = new TreeSet<Long>();
        boolean pending = ownerInput.invalid() || proposed.pending();
        boolean resolvedOwners = false;
        for (Choice choice : choices) {
            var candidate = resolve(lookup, choice, applyOwners);
            if (candidate.id() != null) owners.add(candidate.id());
            resolvedOwners |= candidate.id() != null || !applyOwners && choice.create();
            pending |= candidate.pending();
        }
        boolean explicitEmpty = item.legacy() && !ownerInput.provided() && item.date("GUIDRQ").value() != null;
        var ownersField = Field.sync(beforeOwners, previous.ownerIds(), List.copyOf(owners),
                applyOwners && (!owners.isEmpty() || explicitEmpty));
        return new PersonEdit(applicantField, ownersField, resolvedOwners, pending, proposed.id() == null);
    }

    private static Resolved resolve(OaIssueReferences.People people, Choice choice, boolean apply) {
        return apply ? people.resolve(choice) : new Resolved(choice.id(), choice.pending() || choice.create());
    }

    private static boolean projectWritable(Stored before, Source source) {
        return source == null || !source.customerConfirmed() && Objects.equals(before.integrationProjectId(), source.mapping().projectId());
    }

    private static boolean customerWritable(Stored before, Source source) {
        return source == null || !source.customerConfirmed() && Objects.equals(before.customerId(), source.applied().customerId());
    }

    private record PersonEdit(Field<Long> applicant, Field<List<Long>> owners, boolean resolvedOwners, boolean conflict, boolean missing) {}

    record Prepared(Reservations projects, String originalCustomer, String customerNumber) {}
    record ProjectEdit(Field<Long> field, boolean pending, boolean conflict) {}
    record Change(OaWrite write, Applied applied, Mapping mapping, boolean pendingCustomer, boolean pendingConflict, boolean missingApplicant) {}

    private record Field<T>(T value, T applied) {
        static <T> Field<T> sync(T current, T applied, T desired, boolean ready) {
            return ready && Objects.equals(current, applied) ? new Field<>(desired, desired) : new Field<>(current, applied);
        }

        boolean diverged() {
            return !Objects.equals(value, applied);
        }
    }
}
