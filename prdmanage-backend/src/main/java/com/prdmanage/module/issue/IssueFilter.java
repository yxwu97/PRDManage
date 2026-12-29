package com.prdmanage.module.issue;

import static com.prdmanage.module.issue.IssueTypes.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.TargetType;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

record IssueFilter(String q, Type type, List<Status> status, Long priorityItemId, String moduleItemId,
                   Long rdProjectId, Long integrationProjectId, Long productId, Long deviceModelId,
                   Long softwareProductId, Long proposedBy, Long ownerId, boolean unassignedOwner, boolean overdue,
                   Long userId, boolean unlinked, String oaPending, LocalDate proposedFrom, LocalDate proposedTo,
                   boolean superOverdue, LocalDate completedFrom, LocalDate completedTo) {
    private static final Map<String, String> SORT = Map.of("updateTime", "i.update_time", "issueNo", "i.issue_no",
            "title", "i.title", "proposedOn", "i.proposed_on", "status", "i.status");

    private static final String COMPLETION = "COALESCE(i.actual_completion_date, i.resolved_on, i.closed_on)";

    IssueFilter {
        if (ownerId != null && unassignedOwner) {
            throw IssueChecks.field("unassignedOwner", "无责任人筛选不能与指定责任人同时使用");
        }
        validateProposedYear(proposedFrom, "proposedFrom");
        validateProposedYear(proposedTo, "proposedTo");
        if (proposedFrom != null && proposedTo != null && proposedFrom.isAfter(proposedTo)) {
            throw IssueChecks.field("proposedTo", "申请截止日期不能早于起始日期");
        }
        validateYear(completedFrom, "completedFrom", "完成日期");
        validateYear(completedTo, "completedTo", "完成日期");
        if (completedFrom != null && completedTo != null && completedFrom.isAfter(completedTo)) {
            throw IssueChecks.field("completedTo", "完成截止日期不能早于起始日期");
        }
    }

    Query query(CurrentUser actor, ObjectAccessService access, LocalDate businessDate, int superOverdueDays) {
        var scope = access.scope(actor, TargetType.ISSUE, "i");
        var terms = new ArrayList<String>();
        Map<String, Object> params = new LinkedHashMap<>(scope.parameters());
        terms.add("(" + scope.predicate() + ")");
        add(terms, params, q == null || q.isBlank() ? null : like(q), "search",
                "(i.title LIKE :search ESCAPE '!' OR UPPER(i.issue_no) LIKE UPPER(:search) ESCAPE '!')");
        add(terms, params, type == null ? null : type.name(), "type", "i.type=:type");
        add(terms, params, status == null || status.isEmpty() ? null : status.stream().map(Status::name).toList(),
                "statuses", "i.status IN (:statuses)");
        add(terms, params, priorityItemId, "priority", "i.priority_item_id=:priority");
        if ("UNCLASSIFIED".equals(moduleItemId)) {
            terms.add("i.type='BUG' AND i.module_item_id IS NULL");
        } else if (moduleItemId != null && !moduleItemId.isBlank()) {
            add(terms, params, IssueChecks.id(moduleItemId, "moduleItemId"), "module", "i.module_item_id=:module");
        }
        add(terms, params, rdProjectId, "project", "project.id=:project");
        add(terms, params, integrationProjectId, "integration", "integration.id=:integration");
        add(terms, params, productId, "product", "product.id=:product");
        add(terms, params, deviceModelId, "model", "model.id=:model");
        add(terms, params, softwareProductId, "software", "software.id=:software");
        add(terms, params, proposedBy, "proposer", "i.proposed_by=:proposer");
        add(terms, params, proposedFrom, "proposedFrom", "i.proposed_on >= :proposedFrom");
        add(terms, params, proposedTo, "proposedTo", "i.proposed_on <= :proposedTo");
        add(terms, params, ownerId, "owner", """
                EXISTS (SELECT 1 FROM t_issue_participant p WHERE p.issue_id=i.id AND p.role='OWNER'
                         AND p.user_id=:owner)
                """);
        if (unassignedOwner) {
            terms.add("NOT EXISTS (SELECT 1 FROM t_issue_participant p WHERE p.issue_id=i.id AND p.role='OWNER')");
        }
        addCompletionFilters(terms, params, businessDate, superOverdueDays);
        add(terms, params, userId, "person", """
                (:person IN (i.proposed_by,i.assigned_by,i.resolved_by,i.closed_by)
                 OR EXISTS (SELECT 1 FROM t_issue_participant p WHERE p.issue_id=i.id AND p.user_id=:person))
                """);
        if (unlinked) {
            terms.add("i.rd_project_id IS NULL");
        }
        addOaPending(terms);
        return new Query(" WHERE " + String.join(" AND ", terms), Map.copyOf(params));
    }

    private void addCompletionFilters(List<String> terms, Map<String, Object> params, LocalDate businessDate,
                                      int superOverdueDays) {
        if (overdue || superOverdue) {
            terms.add("i.status<>'CLOSED' AND i.expected_completion_date<:businessDate");
            params.put("businessDate", businessDate);
        }
        if (superOverdue) {
            terms.add("DATEDIFF(:businessDate, i.expected_completion_date) > :superOverdueDays");
            params.put("superOverdueDays", superOverdueDays);
        }
        if (completedFrom != null || completedTo != null) {
            terms.add("i.status IN ('RESOLVED','CLOSED')");
            add(terms, params, completedFrom, "completedFrom", COMPLETION + " >= :completedFrom");
            add(terms, params, completedTo, "completedTo", COMPLETION + " <= :completedTo");
        }
    }

    private void addOaPending(List<String> terms) {
        if (oaPending != null && !oaPending.isBlank()) {
            String predicate = switch (oaPending) {
                case "ALL" -> "(s.pending_customer OR s.pending_product OR s.pending_type OR s.pending_conflict)";
                case "CUSTOMER" -> "s.pending_customer";
                case "PRODUCT" -> "s.pending_product";
                case "TYPE" -> "s.pending_type";
                case "CONFLICT" -> "s.pending_conflict";
                default -> throw IssueChecks.field("oaPending", "请选择有效的 OA 待维护原因");
            };
            terms.add("EXISTS (SELECT 1 FROM t_issue_oa_source s WHERE s.issue_id=i.id AND " + predicate + ")");
        }
    }

    static IssueFilter fromExport(JsonNode node) {
        return new IssueFilter(text(node, "q"), enumValue(text(node, "type"), "type", Type.class),
                exportStatuses(node), id(node, "priorityItemId"), text(node, "moduleItemId"),
                id(node, "rdProjectId"), id(node, "integrationProjectId"), id(node, "productId"),
                id(node, "deviceModelId"), id(node, "softwareProductId"), id(node, "proposedBy"),
                id(node, "ownerId"), flag(node, "unassignedOwner"), flag(node, "overdue"),
                id(node, "userId"), flag(node, "unlinked"), text(node, "oaPending"),
                proposedDate(node == null ? null : node.get("proposedFrom"), "proposedFrom"),
                proposedDate(node == null ? null : node.get("proposedTo"), "proposedTo"),
                flag(node, "superOverdue"),
                proposedDate(node == null ? null : node.get("completedFrom"), "completedFrom"),
                proposedDate(node == null ? null : node.get("completedTo"), "completedTo"));
    }

    static LocalDate proposedDate(String value, String field) {
        return proposedDate(TextNode.valueOf(value), field);
    }

    private static LocalDate proposedDate(JsonNode value, String field) {
        return IssueRules.businessDate(value, null, field, false);
    }

    private static void validateProposedYear(LocalDate date, String field) {
        validateYear(date, field, "申请日期");
    }

    private static void validateYear(LocalDate date, String field, String label) {
        if (date != null && date.getYear() < 1000) {
            throw IssueChecks.field(field, label + "年份不能早于 1000");
        }
    }

    static String exportSort(JsonNode node) {
        if (node == null || node.isNull()) {
            return order(null);
        }
        if (node.isTextual()) {
            return order(node.textValue());
        }
        if (node.isObject() && node.path("field").isTextual() && node.path("direction").isTextual()) {
            return order(node.path("field").textValue() + "," + node.path("direction").textValue());
        }
        throw IssueChecks.field("sort", "请提供排序列和方向");
    }

    static String order(String sort) {
        if (sort == null || sort.isBlank()) {
            return "i.update_time DESC,i.id DESC";
        }
        String[] parts = sort.split(",", -1);
        String direction = parts.length == 1 ? "ASC" : parts[1].toUpperCase(Locale.ROOT);
        if (parts.length > 2 || !SORT.containsKey(parts[0]) || !List.of("ASC", "DESC").contains(direction)) {
            throw IssueChecks.field("sort", "不支持该排序");
        }
        return SORT.get(parts[0]) + " " + direction + ",i.id " + direction;
    }

    static long offset(int pageNum, int pageSize) {
        if (pageNum < 1) {
            throw IssueChecks.field("pageNum", "页码必须大于零");
        }
        if (!List.of(10, 20, 50, 100).contains(pageSize)) {
            throw IssueChecks.field("pageSize", "每页数量仅允许 10、20、50、100");
        }
        return (pageNum - 1L) * pageSize;
    }

    private static List<Status> exportStatuses(JsonNode filters) {
        JsonNode node = filters == null ? null : filters.get("status");
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (node.isTextual()) {
            return Arrays.stream(node.textValue().split(",")).map(String::strip).filter(s -> !s.isEmpty())
                    .map(s -> enumValue(s, "status", Status.class)).toList();
        }
        if (!node.isArray()) {
            throw IssueChecks.field("status", "请提供一个或多个工单状态");
        }
        var statuses = new ArrayList<Status>();
        for (JsonNode item : node) {
            if (!item.isTextual() || item.textValue().isBlank()) {
                throw IssueChecks.field("status", "请选择有效的工单状态");
            }
            statuses.add(enumValue(item.textValue(), "status", Status.class));
        }
        return statuses;
    }

    private static void add(List<String> terms, Map<String, Object> params, Object value, String key, String condition) {
        if (value != null) {
            terms.add(condition);
            params.put(key, value);
        }
    }

    private static String like(String value) {
        return "%" + value.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    private static <E extends Enum<E>> E enumValue(String value, String field, Class<E> type) {
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException ignored) {
            throw IssueChecks.field(field, "不支持该筛选值");
        }
    }

    private static String text(JsonNode filters, String field) {
        JsonNode value = filters == null ? null : filters.get(field);
        String text = IssueChecks.text(value, null, field);
        return text == null || text.isBlank() ? null : text;
    }

    private static Long id(JsonNode filters, String field) {
        return IssueChecks.optionalId(filters == null ? null : filters.get(field), null, field);
    }

    private static boolean flag(JsonNode filters, String field) {
        JsonNode value = filters == null ? null : filters.get(field);
        if (value == null || value.isNull()) {
            return false;
        }
        if (!value.isBoolean()) {
            throw IssueChecks.field(field, "请提供布尔筛选值");
        }
        return value.booleanValue();
    }

    record Query(String where, Map<String, Object> params) {
        Query operationsOnly() {
            return new Query(where + " AND EXISTS (SELECT 1 FROM t_issue_oa_source src WHERE src.issue_id=i.id)", params);
        }
    }
}
