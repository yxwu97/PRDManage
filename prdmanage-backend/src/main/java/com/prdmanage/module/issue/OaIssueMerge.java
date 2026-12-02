package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;
import static com.prdmanage.module.issue.OaIssueSourceMapper.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.issue.IssueHtml.Sanitized;
import com.prdmanage.module.issue.IssueMapper.Stored;
import com.prdmanage.module.issue.OaIssueBatch.Item;
import com.prdmanage.module.issue.OaIssueBatch.Value;
import com.prdmanage.module.issue.OaIssueReferences.Cache;
import com.prdmanage.module.issue.OaIssueReferences.Choice;
import com.prdmanage.module.issue.OaIssueReferences.Reservations;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import org.springframework.stereotype.Component;

@Component
class OaIssueMerge {
    private static final String MISSING_PROBLEM = "<p>OA 原问题描述为空，待补录。</p>";
    private final OaIssueReferences references;
    private final OaIssueSourceMapper sources;
    private final IssueHtml html;
    private final BusinessClock clock;

    OaIssueMerge(OaIssueReferences references, OaIssueSourceMapper sources, IssueHtml html, BusinessClock clock) {
        this.references = references;
        this.sources = sources;
        this.html = html;
        this.clock = clock;
    }

    static boolean editable(Stored issue) {
        return editable(issue.status());
    }

    static boolean editable(Status status) {
        return status == Status.UNASSIGNED || status == Status.IN_PROGRESS;
    }

    static boolean canUseCustomer(Stored issue, Source source) {
        return source == null || editable(issue) && !source.customerConfirmed()
                && Objects.equals(issue.customerId(), source.applied().customerId());
    }

    static String originalCustomer(Item item) {
        String raw = item.originalCustomer();
        if (raw == null) return null;
        String normalized = OaIssueBatch.customerName(raw);
        return normalized.codePointCount(0, normalized.length()) <= 768
                && raw.getBytes(StandardCharsets.UTF_8).length <= 65_535 ? raw : null;
    }

    Reservations reserveArchives(Cache cache, Item item, Stored issue, Source source,
                                 OaWorkflowClient.Token token) {
        var choices = new ArrayList<Choice>();
        if (projectAllowed(issue, source)) choices.add(references.project(cache, item.projectName()));
        if (hardwareAllowed(issue, source)) choices.add(references.hardware(cache, item.product()));
        return references.reserve(choices, token);
    }

    OwnerEdit frozenOwners(CurrentUser actor, Cache cache, Item item, Stored issue, Source source,
                           List<Long> currentOwners) {
        var owners = ownerInput(cache, item, issue, source, currentOwners);
        var people = references.people(actor, cache, owners.candidates());
        return updateOwners(owners, people);
    }

    ProjectEdit project(CurrentUser actor, Cache cache, Item item, Stored issue, Source source,
                        Reservations reservations) {
        Long current = issue == null ? null : issue.integrationProjectId();
        Long prior = source == null ? null : source.mapping().projectId();
        var name = item.projectName();
        var chosen = references.project(cache, name);
        boolean allowed = projectAllowed(issue, source);
        var result = references.project(actor, cache, current, chosen, allowed && name.value() != null, reservations);
        boolean conflict = source != null && name.present()
                && (result.pending() || !allowed && !Objects.equals(current, chosen.id()));
        return new ProjectEdit(result.id(), allowed && !result.pending() ? result.id() : prior,
                result.pending(), conflict);
    }

    private static boolean projectAllowed(Stored issue, Source source) {
        return source == null || !source.customerConfirmed()
                && Objects.equals(issue.integrationProjectId(), source.mapping().projectId());
    }

    private static boolean hardwareAllowed(Stored issue, Source source) {
        return source == null || !source.mapping().productConfirmed()
                && Objects.equals(issue.productId(), source.applied().product().productId());
    }

    private LegacyDefaults legacyDefaults(Stored issue, Source source) {
        return source != null && source.needsLegacyDefaults() ? sources.legacyDefaults(issue.id()) : null;
    }

    private static boolean applicantFallback(Stored issue, Source source, LegacyDefaults defaults) {
        if (source == null) return true;
        if (defaults != null) return Objects.equals(issue.proposedBy(), defaults.proposedBy());
        var previous = source.mapping();
        return previous.proposerFallback() && Objects.equals(issue.proposedBy(), previous.proposedBy());
    }

    private OwnerInput ownerInput(Cache cache, Item item, Stored issue, Source source, List<Long> current) {
        var candidates = item.engineers().names().stream().map(name -> references.person(cache, name)).toList();
        var previous = source == null ? Mapping.EMPTY : source.mapping();
        boolean confirmed = previous.ownersConfirmed() || issue != null && issue.assignedBy() != null;
        boolean allowed = !candidates.isEmpty() && !confirmed && current.equals(previous.ownerIds())
                && (candidates.stream().anyMatch(Choice::active) || !references.hasActivePeople(current));
        return new OwnerInput(current, previous.ownerIds(), candidates, confirmed, allowed);
    }

    private OwnerEdit updateOwners(OwnerInput input, OaIssueReferences.People people) {
        var owners = new Field<>(input.current(), input.applied());
        var chosen = new TreeSet<Long>();
        boolean conflict = false;
        for (var person : input.candidates()) {
            var result = input.allowed() ? people.resolve(person)
                    : new OaIssueReferences.Resolved(person.id(), person.pending() || person.create());
            if (result.id() != null) chosen.add(result.id());
            conflict |= result.pending();
        }
        if (!chosen.isEmpty()) conflict |= owners.merge(List.copyOf(chosen), input.allowed());
        return new OwnerEdit(input.current(), owners.value, owners.applied, input.confirmed(), conflict);
    }

    Draft draft(CurrentUser actor, Item item, Stored issue, Source source, ProjectEdit project,
                String number, boolean numberConflict) {
        return new Draft(actor, item, issue, source, project, number, numberConflict);
    }

    record ProjectEdit(Long id, Long applied, boolean pending, boolean conflict) {}
    private record OwnerInput(List<Long> current, List<Long> applied, List<Choice> candidates, boolean confirmed,
                              boolean allowed) {}
    record OwnerEdit(List<Long> before, List<Long> after, List<Long> applied, boolean confirmed, boolean conflict) {
        boolean changed() { return !before.equals(after); }
    }
    record Change(OaIdentity identity, String title, Sanitized problem, Sanitized solution, Long customer,
                  IssueObjectLinks.Links links, WorkOrderFields workOrder, OwnerEdit owners,
                  Applied applied, Mapping mapping, Flags flags, boolean changed) {}

    class Draft {
        private final CurrentUser actor;
        private final Item item;
        private final Stored issue;
        private final Source source;
        private final ProjectEdit project;
        private final String number;
        private final boolean creating;
        private final Mapping previous;
        private final Field<String> title;
        private final Field<String> problem;
        private final Field<String> solution;
        private final Field<Long> customer;
        private final Field<Long> hardware;
        private final Field<Long> proposer;
        private final Field<LocalDate> proposedOn;
        private boolean proposerFallback;
        private boolean dateFallback;
        private boolean conflict;
        private boolean pendingProduct;
        private OwnerEdit owners;
        private WorkOrder workOrder;

        Draft(CurrentUser actor, Item item, Stored issue, Source source, ProjectEdit project,
              String number, boolean numberConflict) {
            this.actor = actor;
            this.item = item;
            this.issue = issue;
            this.source = source;
            this.project = project;
            this.number = number;
            creating = source == null;
            previous = creating ? Mapping.EMPTY : source.mapping();
            Applied applied = creating ? new Applied(null, null, null, Product.NONE) : source.applied();
            title = new Field<>(creating ? null : issue.title(), applied.title());
            problem = new Field<>(creating ? null : issue.problemHtml(), applied.problemHtml());
            solution = new Field<>(creating ? null : issue.solutionHtml(), previous.solutionHtml());
            customer = new Field<>(creating ? null : issue.customerId(), applied.customerId());
            hardware = new Field<>(creating ? null : issue.productId(), applied.product().productId());
            proposer = new Field<>(creating ? actor.id() : issue.proposedBy(), previous.proposedBy());
            proposedOn = new Field<>(creating ? clock.businessDate() : issue.proposedOn(), previous.proposedOn());
            conflict = numberConflict || project.conflict() || item.differentRows();
        }

        Change apply(Cache cache, List<Long> currentOwners, String customerNo, Reservations reservations) {
            content();
            updateCustomer(customerNo);
            hardware(cache, reservations);
            people(cache, currentOwners);
            return finish();
        }

        private void content() {
            var description = item.problem();
            String body = description.html();
            if (creating || !body.isEmpty()) {
                String clean = html.sanitize(body.isEmpty() ? MISSING_PROBLEM : body, "problemHtml").html();
                conflict |= title.merge(description.title(), true);
                conflict |= problem.merge(clean, true);
            }
            var result = item.solution();
            conflict |= result.invalid();
            if (result.value() != null) {
                var clean = html.optionalSanitize(OaIssueText.html(result.value()), "solutionHtml");
                if (clean != null) conflict |= solution.merge(clean.html(), true);
            }
            workOrder = new WorkOrder(creating ? WorkOrderFields.EMPTY : issue.workOrderFields(), previous.fields());
            conflict |= workOrder.merge(item);
            if (!creating && !item.values("RENWULX").isEmpty() && item.type() != issue.type()) conflict = true;
        }

        private void updateCustomer(String customerNo) {
            String original = originalCustomer(item);
            if (original == null) {
                conflict |= item.name("KEHMC").present();
                return;
            }
            boolean allowed = canUseCustomer(issue, source);
            Long candidate = allowed ? sources.ensureCustomer(original, customerNo)
                    : sources.customer(OaIssueBatch.customerName(original));
            conflict |= candidate == null || customer.merge(candidate, allowed);
        }

        private void hardware(Cache cache, Reservations reservations) {
            var input = item.product();
            boolean allowed = hardwareAllowed(issue, source);
            var choice = references.hardware(cache, input);
            boolean unresolved = choice.pending();
            if (input.present()) {
                if (allowed && (choice.create() || choice.id() != null)) {
                    var result = references.hardware(actor, cache, choice, reservations);
                    unresolved |= result.pending();
                    conflict |= result.pending();
                    if (result.id() != null) conflict |= hardware.merge(result.id(), true);
                } else {
                    conflict |= choice.pending() || choice.create() || choice.id() != null
                            && hardware.merge(choice.id(), false);
                }
            }
            boolean effective = sources.effectiveProduct(hardware.value);
            pendingProduct = input.present() && (!effective || allowed && unresolved)
                    || !input.present() && !creating && source.flags().product() && !effective;
        }

        private void people(Cache cache, List<Long> currentOwners) {
            var applicant = references.person(cache, item.name("SHENQR"));
            var input = ownerInput(cache, item, issue, source, currentOwners);
            var candidates = new ArrayList<>(input.candidates());
            candidates.add(applicant);
            var selected = references.people(actor, cache, candidates);
            updateApplicant(applicant, selected);
            owners = updateOwners(input, selected);
            conflict |= owners.conflict();
        }

        private void updateApplicant(Choice applicant, OaIssueReferences.People people) {
            var defaults = legacyDefaults(issue, source);
            proposerFallback = applicantFallback(issue, source, defaults);
            dateFallback = creating || (defaults != null
                    ? Objects.equals(proposedOn.value, defaults.proposedOn()) : previous.dateFallback() && proposedOn.untouched());
            if (proposerFallback) {
                var person = people.resolve(applicant);
                proposerFallback = person.id() == null;
                proposer.accept(proposerFallback ? proposer.value : person.id());
                conflict |= proposerFallback;
            } else {
                conflict |= applicant.pending() || applicant.name() != null && !Objects.equals(proposer.value, applicant.id());
            }
            updateProposedOn(item.date("SHENQRQ"));
        }

        private void updateProposedOn(Value<LocalDate> date) {
            if (dateFallback && date.value() != null) {
                proposedOn.accept(date.value());
                dateFallback = false;
            } else if (dateFallback) {
                proposedOn.accept(proposedOn.value);
                conflict = true;
            } else {
                conflict |= date.invalid() || date.value() != null && !Objects.equals(proposedOn.value, date.value());
            }
        }

        private Change finish() {
            var order = workOrder.current();
            var links = new IssueObjectLinks.Links(project.id(), hardware.value,
                    creating ? null : issue.deviceModelId(), creating ? null : issue.softwareProductId());
            var priorProduct = creating ? Product.NONE : source.applied().product();
            var applied = new Applied(title.applied, problem.applied, customer.applied,
                    new Product(hardware.applied, priorProduct.deviceModelId(), priorProduct.softwareProductId()));
            var mapping = new Mapping(proposer.applied, proposedOn.applied, proposerFallback, dateFallback, project.applied(),
                    solution.applied, workOrder.applied(), owners.applied(), owners.confirmed(), previous.productConfirmed(),
                    previous.historicalClosed());
            boolean customerPending = (creating || !source.customerConfirmed())
                    && (customer.value == null || project.pending());
            var flags = new Flags(customerPending, pendingProduct, creating || !source.typeConfirmed(), conflict);
            boolean changed = creating || title.changed() || problem.changed() || solution.changed() || customer.changed()
                    || hardware.changed() || proposer.changed() || proposedOn.changed() || owners.changed()
                    || !Objects.equals(project.id(), issue.integrationProjectId()) || !order.equals(issue.workOrderFields())
                    || !number.equals(issue.issueNo());
            return new Change(new OaIdentity(number, proposer.value, proposedOn.value), title.value,
                    bodyChange(problem), bodyChange(solution), customer.value, links, order, owners,
                    applied, mapping, flags, changed);
        }
    }

    private static Sanitized bodyChange(Field<String> body) {
        return body.changed() ? new Sanitized(body.value, List.of()) : null;
    }

    record WorkOrder(Field<String> custom, Field<String> task, Field<String> code, Field<String> self,
                     Field<LocalDate> required, Field<LocalDate> expected) {
        WorkOrder(WorkOrderFields current, WorkOrderFields prior) {
            this(new Field<>(current.customIntegrationType(), prior.customIntegrationType()),
                    new Field<>(current.oaTaskType(), prior.oaTaskType()),
                    new Field<>(current.codeOrStructureChange(), prior.codeOrStructureChange()),
                    new Field<>(current.operationsSelfHandling(), prior.operationsSelfHandling()),
                    new Field<>(current.requiredCompletionDate(), prior.requiredCompletionDate()),
                    new Field<>(current.expectedCompletionDate(), prior.expectedCompletionDate()));
        }

        boolean merge(Item item) {
            boolean conflict = custom.merge(item.text("DINGZHIDJLX"));
            conflict |= task.merge(item.text("RENWULX"));
            conflict |= code.merge(item.text("XIUGDM"));
            conflict |= self.merge(item.text("YUNWCL"));
            conflict |= required.merge(item.date("YUJJCRQ"));
            conflict |= mergeExpectedDate(item, expected);
            return conflict;
        }

        WorkOrderFields current() {
            return new WorkOrderFields(custom.value, task.value, code.value, self.value, required.value, expected.value);
        }

        WorkOrderFields applied() {
            return new WorkOrderFields(custom.applied, task.applied, code.applied, self.applied, required.applied,
                    expected.applied);
        }
    }

    record ExpectedDate(LocalDate value, LocalDate applied, boolean conflict) {}

    static ExpectedDate expectedDate(Item item, LocalDate value, LocalDate applied) {
        var field = new Field<>(value, applied);
        boolean conflict = mergeExpectedDate(item, field);
        return new ExpectedDate(field.value, field.applied, conflict);
    }

    private static boolean mergeExpectedDate(Item item, Field<LocalDate> expected) {
        var engineers = item.engineers();
        if (engineers.empty()) {
            if (!expected.untouched() && expected.value != null) return true;
            expected.accept(null);
            return false;
        }
        return engineers.names().isEmpty() || expected.merge(item.expectedCompletionDate());
    }

    /** Retain the last automatically applied value when a manual change wins. */
    private static final class Field<T> {
        final T original;
        T value;
        T applied;

        Field(T value, T applied) {
            this.original = value;
            this.value = value;
            this.applied = applied;
        }

        boolean untouched() { return Objects.equals(value, applied); }
        boolean changed() { return !Objects.equals(original, value); }

        void accept(T proposal) {
            value = applied = proposal;
        }

        boolean merge(Value<T> proposal) {
            return proposal.invalid() || proposal.value() != null && merge(proposal.value(), true);
        }

        boolean merge(T proposal, boolean allowed) {
            if (allowed && untouched()) {
                accept(proposal);
                return false;
            }
            return !Objects.equals(value, proposal);
        }
    }
}
