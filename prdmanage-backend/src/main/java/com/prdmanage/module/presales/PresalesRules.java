package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.issue.IssueChecks;
import com.prdmanage.module.issue.IssueObjectLinks.Links;
import com.prdmanage.module.presales.PresalesMapper.Stored;
import com.prdmanage.module.presales.PresalesMapper.Values;
import com.prdmanage.module.system.SystemLookups;
import java.time.LocalDate;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
class PresalesRules {
    private final SystemLookups lookups;

    PresalesRules(SystemLookups lookups) {
        this.lookups = lookups;
    }

    Draft create(CurrentUser actor, Create input, LocalDate today) {
        var proposer = IssueChecks.nullableLinkId(input.proposedBy(), actor.id(), "proposedBy");
        var proposedOn = date(input.proposedOn(), today, "proposedOn");
        return new Draft(IssueChecks.title(input.title()), input.importanceItemId(), input.urgencyItemId(),
                IssueChecks.nullableLinkId(input.rdProjectId(), null, "rdProjectId"),
                links(input.integrationProjectId(), input.productId(), input.deviceModelId(), input.softwareProductId(), Links.EMPTY),
                proposer == null ? actor.id() : proposer, proposedOn == null ? today : proposedOn,
                date(input.requiredCompletionDate(), null, "requiredCompletionDate"),
                date(input.expectedCompletionDate(), null, "expectedCompletionDate"),
                IssueChecks.boundedText(input.description(), "description"));
    }

    static void requireEditableExpectedDate(Workflow workflow) {
        if (workflow == Workflow.SER01 || workflow == Workflow.SER02) {
            throw IssueChecks.field("expectedCompletionDate", "预计完成日期仅由 OA 同步，保存时请省略该字段");
        }
    }

    Draft edit(CurrentUser actor, Stored before, Update input) {
        var proposer = IssueChecks.nullableLinkId(input.proposedBy(), before.proposedBy(), "proposedBy");
        var proposedOn = date(input.proposedOn(), before.proposedOn(), "proposedOn");
        if (proposedOn == null) throw IssueChecks.field("proposedOn", "请填写提出日期");
        return new Draft(input.title() == null ? before.title() : IssueChecks.title(input.title()),
                IssueChecks.optionalId(input.importanceItemId(), before.importanceItemId(), "importanceItemId"),
                IssueChecks.optionalId(input.urgencyItemId(), before.urgencyItemId(), "urgencyItemId"),
                IssueChecks.nullableLinkId(input.rdProjectId(), before.rdProjectId(), "rdProjectId"),
                links(input.integrationProjectId(), input.productId(), input.deviceModelId(), input.softwareProductId(),
                        before.links()),
                proposer == null ? actor.id() : proposer, proposedOn,
                date(input.requiredCompletionDate(), before.requiredCompletionDate(), "requiredCompletionDate"),
                date(input.expectedCompletionDate(), before.expectedCompletionDate(), "expectedCompletionDate"),
                IssueChecks.boundedText(IssueChecks.text(input.description(), before.description(), "description"), "description"));
    }

    private static Links links(JsonNode integration, JsonNode product, JsonNode model, JsonNode software, Links before) {
        return new Links(IssueChecks.nullableLinkId(integration, before.integrationProjectId(), "integrationProjectId"),
                IssueChecks.nullableLinkId(product, before.productId(), "productId"),
                IssueChecks.nullableLinkId(model, before.deviceModelId(), "deviceModelId"),
                IssueChecks.nullableLinkId(software, before.softwareProductId(), "softwareProductId"));
    }

    void validate(Draft draft, Stored before) {
        validateItem(draft.importanceItemId(), before == null ? null : before.importanceItemId(),
                "ISSUE_IMPORTANCE", "importanceItemId");
        validateItem(draft.urgencyItemId(), before == null ? null : before.urgencyItemId(),
                "ISSUE_URGENCY", "urgencyItemId");
        if (before == null || draft.proposedBy() != before.proposedBy()) {
            lookups.requireActiveUser(draft.proposedBy(), "proposedBy");
        }
    }

    private void validateItem(Long desired, Long previous, String dictionary, String field) {
        if (desired != null && !Objects.equals(desired, previous)) {
            lookups.requireActiveDictionaryItem(desired, dictionary, field);
        }
    }

    static LocalDate date(JsonNode raw, LocalDate previous, String field) {
        var result = IssueChecks.businessDate(raw, previous, field, true);
        if (result != null && result.getYear() < 1000) {
            throw IssueChecks.field(field, "日期年份不能早于 1000");
        }
        return result;
    }

    static Status status(String value) {
        if (value != null) {
            try {
                return Status.valueOf(value);
            } catch (IllegalArgumentException ignored) {
                // Invalid status uses the same field error as an absent value.
            }
        }
        throw IssueChecks.field("status", "请选择有效的处理状态");
    }

    static Status editStatus(Stored before, Update input) {
        var target = IssueChecks.present(input.status()) ? status(IssueChecks.text(input.status(), null, "status")) : before.status();
        if (target == Status.UNASSIGNED && input.participants() != null && !input.participants().isEmpty()) {
            throw IssueChecks.field("participants", "未分派的售前技术支持不能设置参与人");
        }
        return target;
    }

    static LocalDate editActualDate(Stored before, Update input, Status target) {
        var result = date(input.actualCompletionDate(), before.actualCompletionDate(), "actualCompletionDate");
        if (PresalesLifecycleEdits.terminal(before.status()) && !PresalesLifecycleEdits.terminal(target)
                && IssueChecks.present(input.actualCompletionDate()) && result != null) {
            throw IssueChecks.field("actualCompletionDate", "重新打开售前技术支持时须清空实际完成日期");
        }
        return result;
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "售前技术支持不存在");
    }

    static ApiException versionConflict() {
        return new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "售前技术支持已更新，请重新读取");
    }

    static ApiException invalidTransition() {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_TRANSITION", "当前状态不支持该售前技术支持动作");
    }

    record Draft(String title, Long importanceItemId, Long urgencyItemId, Long rdProjectId, Links links,
                 long proposedBy, LocalDate proposedOn, LocalDate requiredCompletionDate, LocalDate expectedCompletionDate,
                 String description) {
        Values values(String number, Long customer, PresalesContent.Edits content, Stored before) {
            return new Values(number, title, importanceItemId, urgencyItemId, rdProjectId, links, customer,
                    proposedBy, proposedOn, content.requirementOr(before == null ? null : before.requirementHtml()),
                    content.solutionOr(before == null ? null : before.solutionHtml()),
                    content.reportOr(before == null ? null : before.reportHtml()), description, requiredCompletionDate,
                    expectedCompletionDate);
        }
    }
}
