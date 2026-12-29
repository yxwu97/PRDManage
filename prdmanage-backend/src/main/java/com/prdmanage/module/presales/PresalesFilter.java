package com.prdmanage.module.presales;

import static com.prdmanage.module.presales.PresalesTypes.Status;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.issue.IssueChecks;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

record PresalesFilter(PresalesTypes.Workflow workflow, String q, List<Status> status, String oaPending, Long importanceItemId, Long urgencyItemId,
                      Long rdProjectId, Long integrationProjectId, Long productId, Long deviceModelId,
                      Long softwareProductId, Long proposedBy, LocalDate proposedFrom, LocalDate proposedTo,
                      Long ownerId, boolean unassignedOwner, boolean overdue, boolean unlinked,
                      boolean superOverdue, LocalDate completedFrom, LocalDate completedTo,
                      LocalDate expectedFrom, LocalDate expectedTo) {
    private static final Map<String, String> SORT = Map.of("updateTime", "s.update_time",
            "supportNo", "s.support_no", "title", "s.title", "proposedOn", "s.proposed_on", "status", "s.status");

    PresalesFilter {
        if (ownerId != null && unassignedOwner) {
            throw IssueChecks.field("unassignedOwner", "无责任人筛选不能与指定责任人同时使用");
        }
        if (proposedFrom != null && proposedTo != null && proposedFrom.isAfter(proposedTo)) {
            throw IssueChecks.field("proposedTo", "提出截止日期不能早于起始日期");
        }
        if (expectedFrom != null && expectedTo != null && expectedFrom.isAfter(expectedTo)) {
            throw IssueChecks.field("expectedTo", "预计完成截止日期不能早于起始日期");
        }
        if (completedFrom != null && completedTo != null && completedFrom.isAfter(completedTo)) {
            throw IssueChecks.field("completedTo", "完成截止日期不能早于起始日期");
        }
    }

    Query query(CurrentUser actor, ObjectAccessService access, LocalDate businessDate, int superOverdueDays) {
        var scope = access.scope(actor, TargetType.PRESALES_SUPPORT, "s");
        var terms = new ArrayList<String>();
        Map<String, Object> params = new LinkedHashMap<>(scope.parameters());
        terms.add("(" + scope.predicate() + ")");
        terms.add("s.workflow_type=:workflowType");
        params.put("workflowType", workflow.name());
        if (q != null && !q.isBlank()) {
            if (q.length() > 200) throw IssueChecks.field("q", "关键字不能超过 200 字");
            params.put("q", "%" + q.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
            terms.add("(s.title LIKE :q ESCAPE '!' OR s.support_no LIKE :q ESCAPE '!')");
        }
        if (status != null && !status.isEmpty()) {
            add(terms, params, status.stream().map(Status::name).distinct().toList(), "statuses", "s.status IN (:statuses)");
        }
        add(terms, params, importanceItemId, "importance", "s.importance_item_id=:importance");
        add(terms, params, urgencyItemId, "urgency", "s.urgency_item_id=:urgency");
        add(terms, params, rdProjectId, "project", "project.id=:project");
        add(terms, params, integrationProjectId, "integrationId", "integration.id=:integrationId");
        add(terms, params, productId, "product", "product.id=:product");
        add(terms, params, deviceModelId, "model", "model.id=:model");
        add(terms, params, softwareProductId, "software", "software.id=:software");
        add(terms, params, proposedBy, "proposer", "NOT s.proposer_missing AND s.proposed_by=:proposer");
        add(terms, params, proposedFrom, "proposedFrom", "s.proposed_on>=:proposedFrom");
        add(terms, params, proposedTo, "proposedTo", "s.proposed_on<=:proposedTo");
        addOwnerFilters(terms, params);
        addDateFilters(terms, params, businessDate, superOverdueDays);
        if (unlinked) terms.add("s.rd_project_id IS NULL");
        if (oaPending != null && !oaPending.isBlank()) terms.add(oaPendingPredicate(oaPending));
        return new Query(" WHERE " + String.join(" AND ", terms), Map.copyOf(params));
    }

    private void addDateFilters(List<String> terms, Map<String, Object> params, LocalDate businessDate, int superOverdueDays) {
        if ((workflow == PresalesTypes.Workflow.SER01 || workflow == PresalesTypes.Workflow.SER02)
                && (expectedFrom != null || expectedTo != null || overdue || superOverdue)) {
            terms.add("EXISTS (SELECT 1 FROM t_presales_oa_source os WHERE os.support_id=s.id)");
        }
        add(terms, params, expectedFrom, "expectedFrom", "s.expected_completion_date>=:expectedFrom");
        add(terms, params, expectedTo, "expectedTo", "s.expected_completion_date<=:expectedTo");
        if (overdue || superOverdue) add(terms, params, businessDate, "businessDate",
                "s.status<>'CLOSED' AND s.expected_completion_date<:businessDate");
        if (superOverdue) add(terms, params, superOverdueDays, "superOverdueDays",
                "DATEDIFF(:businessDate, s.expected_completion_date)>:superOverdueDays");
        if (completedFrom == null && completedTo == null) return;
        terms.add("s.status IN ('RESOLVED','CLOSED')");
        String date = "COALESCE(s.actual_completion_date,s.resolved_on,s.closed_on)";
        add(terms, params, completedFrom, "completedFrom", date + ">=:completedFrom");
        add(terms, params, completedTo, "completedTo", date + "<=:completedTo");
    }

    private void addOwnerFilters(List<String> terms, Map<String, Object> parameters) {
        String owners = " FROM t_presales_support_participant p WHERE p.support_id=s.id AND p.role='OWNER'";
        add(terms, parameters, ownerId, "owner", "EXISTS (SELECT 1" + owners + " AND p.user_id=:owner)");
        if (unassignedOwner) terms.add("NOT EXISTS (SELECT 1" + owners + ")");
    }

    private static String oaPendingPredicate(String pending) {
        String flags = switch (pending) {
            case "ALL" -> "(oa.pending_customer OR oa.pending_conflict)";
            case "CUSTOMER" -> "oa.pending_customer";
            case "CONFLICT" -> "oa.pending_conflict";
            default -> throw IssueChecks.field("oaPending", "请选择有效的 OA 待维护类型");
        };
        return "EXISTS (SELECT 1 FROM t_presales_oa_source oa WHERE oa.support_id=s.id AND " + flags + ")";
    }

    static PresalesFilter fromExport(JsonNode input) {
        if (input == null || input.isNull()) input = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        if (!input.isObject()) throw IssueChecks.field("filters", "请提供筛选对象");
        var type = input.has("workflowType") ? input.get("workflowType").asText("") : null;
        return new PresalesFilter(PresalesTypes.Workflow.parse(type), text(input, "q"), statuses(input.get("status")), text(input, "oaPending"),
                id(input, "importanceItemId"), id(input, "urgencyItemId"), id(input, "rdProjectId"),
                id(input, "integrationProjectId"), id(input, "productId"), id(input, "deviceModelId"),
                id(input, "softwareProductId"), id(input, "proposedBy"), PresalesRules.date(input.get("proposedFrom"), null, "proposedFrom"),
                PresalesRules.date(input.get("proposedTo"), null, "proposedTo"), id(input, "ownerId"),
                flag(input, "unassignedOwner"), flag(input, "overdue"), flag(input, "unlinked"),
                flag(input, "superOverdue"), PresalesRules.date(input.get("completedFrom"), null, "completedFrom"),
                PresalesRules.date(input.get("completedTo"), null, "completedTo"),
                PresalesRules.date(input.get("expectedFrom"), null, "expectedFrom"),
                PresalesRules.date(input.get("expectedTo"), null, "expectedTo"));
    }

    private static List<Status> statuses(JsonNode node) {
        if (node == null || node.isNull()) return List.of();
        if (node.isTextual()) {
            if (node.textValue().isBlank()) return List.of();
            return Arrays.stream(node.textValue().split(",", -1)).map(PresalesRules::status).toList();
        }
        if (!node.isArray()) throw IssueChecks.field("status", "请选择有效的处理状态");
        List<Status> result = new ArrayList<>();
        for (var value : node) result.add(PresalesRules.status(IssueChecks.text(value, null, "status")));
        return List.copyOf(result);
    }

    static String order(String sort) {
        if (sort == null || sort.isBlank()) return "s.update_time DESC,s.id DESC";
        var parts = sort.split(",", -1);
        if (parts.length != 2 || !SORT.containsKey(parts[0])
                || !("ASC".equalsIgnoreCase(parts[1]) || "DESC".equalsIgnoreCase(parts[1]))) {
            throw IssueChecks.field("sort", "请选择有效的排序方式");
        }
        String direction = "ASC".equalsIgnoreCase(parts[1]) ? " ASC" : " DESC";
        return SORT.get(parts[0]) + direction + ",s.id" + direction;
    }

    static long offset(int pageNum, int pageSize) {
        if (pageNum < 1 || !List.of(10, 20, 50, 100).contains(pageSize)) {
            throw IssueChecks.field("pageSize", "页码须为正整数，每页条数可选 10、20、50 或 100");
        }
        return (long) (pageNum - 1) * pageSize;
    }

    private static String text(JsonNode input, String field) {
        return IssueChecks.text(input.get(field), null, field);
    }

    private static Long id(JsonNode input, String field) {
        return IssueChecks.optionalId(input.get(field), null, field);
    }

    private static boolean flag(JsonNode input, String field) {
        var value = input.get(field);
        if (value == null) return false;
        if (!value.isBoolean()) throw IssueChecks.field(field, "请提供布尔筛选值");
        return value.booleanValue();
    }

    private static void add(List<String> terms, Map<String, Object> params, Object value, String key, String sql) {
        if (value != null) {
            terms.add(sql);
            params.put(key, value);
        }
    }

    record Query(String where, Map<String, Object> params) {}
}
