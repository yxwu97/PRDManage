package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.Status.*;
import static com.prdmanage.module.issue.IssueTypes.Type.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.module.issue.IssueHtml.Sanitized;
import com.prdmanage.module.issue.IssueMapper.Stored;
import com.prdmanage.module.issue.IssueMapper.Values;
import com.prdmanage.module.issue.IssueObjectLinks.Links;
import com.prdmanage.module.issue.IssueTypes.Create;
import com.prdmanage.module.issue.IssueTypes.Role;
import com.prdmanage.module.issue.IssueTypes.Status;
import com.prdmanage.module.issue.IssueTypes.Type;
import com.prdmanage.module.issue.IssueTypes.Update;
import com.prdmanage.module.issue.IssueTypes.WorkOrderFields;
import com.prdmanage.module.system.SystemLookups;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

@Component
class IssueRules {
    private final SystemLookups lookups;

    IssueRules(SystemLookups lookups) {
        this.lookups = lookups;
    }

    Values create(Create input, Sanitized problem, String solution, WorkOrderFields order) {
        return new Values(IssueChecks.title(input.title()), input.type(), input.priorityItemId(),
                input.importanceItemId(), input.urgencyItemId(), module(input.type(), input.moduleItemId(), true),
                input.rdProjectId(), Links.from(input), problem.html(),
                IssueChecks.boundedText(input.reproductionSteps(), "reproductionSteps"),
                IssueChecks.boundedText(input.description(), "description"), solution, order);
    }

    WorkOrderFields createWorkOrder(Create input) {
        return new WorkOrderFields(
                orderText(input.customIntegrationType(), null, "customIntegrationType"),
                orderText(input.oaTaskType(), null, "oaTaskType"),
                orderText(input.codeOrStructureChange(), null, "codeOrStructureChange"),
                orderText(input.operationsSelfHandling(), null, "operationsSelfHandling"),
                businessDate(input.requiredCompletionDate(), null, "requiredCompletionDate", true),
                businessDate(input.expectedCompletionDate(), null, "expectedCompletionDate", true));
    }

    Values edit(Stored before, Update input, Sanitized problem, String solution, Long project, Links links) {
        Type type = input.type() == null ? before.type() : input.type();
        var moduleId = IssueChecks.optionalId(input.moduleItemId(), before.moduleItemId(), "moduleItemId");
        return new Values(input.title() == null ? before.title() : IssueChecks.title(input.title()), type,
                IssueChecks.optionalId(input.priorityItemId(), before.priorityItemId(), "priorityItemId"),
                IssueChecks.optionalId(input.importanceItemId(), before.importanceItemId(), "importanceItemId"),
                IssueChecks.optionalId(input.urgencyItemId(), before.urgencyItemId(), "urgencyItemId"),
                module(type, moduleId, IssueChecks.present(input.moduleItemId())), project, links,
                problem == null ? before.problemHtml() : problem.html(),
                editedText(input.reproductionSteps(), before.reproductionSteps(), "reproductionSteps"),
                editedText(input.description(), before.description(), "description"), solution, editWorkOrder(before, input));
    }

    private static WorkOrderFields editWorkOrder(Stored before, Update input) {
        var order = before.workOrderFields();
        return new WorkOrderFields(
                orderText(input.customIntegrationType(), order.customIntegrationType(), "customIntegrationType"),
                orderText(input.oaTaskType(), order.oaTaskType(), "oaTaskType"),
                orderText(input.codeOrStructureChange(), order.codeOrStructureChange(), "codeOrStructureChange"),
                orderText(input.operationsSelfHandling(), order.operationsSelfHandling(), "operationsSelfHandling"),
                businessDate(input.requiredCompletionDate(), order.requiredCompletionDate(), "requiredCompletionDate", true),
                businessDate(input.expectedCompletionDate(), order.expectedCompletionDate(), "expectedCompletionDate", true));
    }

    private static String orderText(JsonNode input, String previous, String field) {
        if (!IssueChecks.present(input)) return previous;
        String value = IssueChecks.text(input, null, field);
        if (value == null || value.isBlank()) return null;
        String trimmed = value.strip();
        if (trimmed.codePointCount(0, trimmed.length()) > 120) {
            throw IssueChecks.field(field, "不能超过 120 字符");
        }
        return trimmed;
    }

    static LocalDate businessDate(JsonNode input, LocalDate previous, String field, boolean allowBlank) {
        if (!IssueChecks.present(input)) return previous;
        String value = IssueChecks.text(input, null, field);
        if (value == null || (allowBlank && value.isBlank())) return null;
        String date = allowBlank ? value.strip() : value;
        try {
            if (date.matches("(?!0000)[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                return LocalDate.parse(date);
            }
        } catch (DateTimeParseException ignored) {
            // Invalid calendar dates return the same field error as malformed input.
        }
        throw IssueChecks.field(field, "请输入有效日期，格式为 YYYY-MM-DD");
    }

    static LocalDate closedDate(JsonNode input, Status target) {
        if (!IssueChecks.present(input) || input.isNull() || (input.isTextual() && input.textValue().isEmpty())) {
            return null;
        }
        if (target != CLOSED) {
            throw IssueChecks.field("closedOn", "仅已关闭工单可设置关闭日期");
        }
        return businessDate(input, null, "closedOn", false);
    }

    void validateDictionaries(Values values, Stored before) {
        validatePriority(values.priorityItemId(), before == null ? null : before.priorityItemId());
        validate(values.importanceItemId(), before == null ? null : before.importanceItemId(),
                "ISSUE_IMPORTANCE", "importanceItemId");
        validate(values.urgencyItemId(), before == null ? null : before.urgencyItemId(),
                "ISSUE_URGENCY", "urgencyItemId");
        validate(values.moduleItemId(), before == null ? null : before.moduleItemId(),
                "ISSUE_PRODUCT_MODULE", "moduleItemId");
    }

    Long editedPriority(Stored before, JsonNode input) {
        if (before.status() == CLOSED) {
            throw IssueChecks.invalidTransition("已关闭的工单不可调整优先级");
        }
        if (!IssueChecks.present(input)) {
            throw IssueChecks.field("priorityItemId", "请选择优先级或未设置");
        }
        Long desired = IssueChecks.optionalId(input, before.priorityItemId(), "priorityItemId");
        validatePriority(desired, before.priorityItemId());
        return desired;
    }

    private void validatePriority(Long desired, Long current) {
        validate(desired, current, "ISSUE_PRIORITY", "priorityItemId");
    }

    Status requireEditable(Stored before, Update request) {
        Status target = editStatus(before.status(), request.status());
        boolean changing = target != before.status();
        if (changing && target == UNASSIGNED && request.participants() != null) {
            throw IssueChecks.field("participants", "改为未分派时不能同时编辑参与人");
        }
        if (terminal(before.status())) {
            requireLifecycleOnly(request, target == IN_PROGRESS);
            return target;
        }
        if (before.status() == IN_PROGRESS && request.type() != null && request.type() != before.type()) {
            throw IssueChecks.invalidTransition("分派后的工单不可更改类型");
        }
        if (before.status() == UNASSIGNED && target != IN_PROGRESS
                && request.participants() != null && !request.participants().isEmpty()) {
            throw IssueChecks.invalidTransition("请通过分派动作设置工单参与人");
        }
        return target;
    }

    static boolean terminal(Status status) {
        return status == RESOLVED || status == CLOSED;
    }

    private static Status editStatus(Status previous, JsonNode input) {
        if (!IssueChecks.present(input)) return previous;
        if (input.isTextual()) {
            try {
                return Status.valueOf(input.textValue());
            } catch (IllegalArgumentException ignored) {
                // Reject unsupported enum values with the same field error.
            }
        }
        throw IssueChecks.field("status", "请选择有效的工单状态");
    }

    private static void requireLifecycleOnly(Update request, boolean reopening) {
        boolean protectedFields = request.confirmOaType() != null || request.type() != null || request.title() != null
                || request.attachmentFileIds() != null || request.problemImageFileIds() != null
                || request.solutionImageFileIds() != null || Stream.of(request.priorityItemId(), request.importanceItemId(),
                request.urgencyItemId(), request.moduleItemId(), request.rdProjectId(), request.integrationProjectId(),
                request.productId(), request.deviceModelId(), request.softwareProductId(), request.problemHtml(),
                request.reproductionSteps(), request.description(), request.customIntegrationType(), request.oaTaskType(),
                request.codeOrStructureChange(), request.operationsSelfHandling(), request.requiredCompletionDate(),
                request.expectedCompletionDate(), request.solutionHtml()).anyMatch(IssueChecks::present);
        if (protectedFields) {
            throw IssueChecks.invalidTransition("已解决或已关闭的工单仅可修改状态、实际完成日期和关闭日期");
        }
        if (request.participants() != null && (!reopening || request.participants().stream()
                .anyMatch(person -> person.role() != Role.OWNER))) {
            throw IssueChecks.field("participants", "已解决或已关闭的工单仅可在改为处理中时设置责任人");
        }
    }

    private static Long module(Type type, Long requested, boolean explicit) {
        if (type == BUG) {
            return requested;
        }
        if (explicit && requested != null) {
            throw IssueChecks.field("moduleItemId", "仅 Bug 可设置产品模块");
        }
        return null;
    }

    private void validate(Long desired, Long current, String dictionary, String field) {
        if (desired != null && !Objects.equals(desired, current)) {
            lookups.requireActiveDictionaryItem(desired, dictionary, field);
        }
    }

    private static String editedText(JsonNode raw, String existing, String field) {
        return IssueChecks.boundedText(IssueChecks.text(raw, existing, field), field);
    }
}
