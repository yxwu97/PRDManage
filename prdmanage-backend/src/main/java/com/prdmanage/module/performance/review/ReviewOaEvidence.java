package com.prdmanage.module.performance.review;

import static com.prdmanage.common.BusinessClock.BUSINESS_ZONE;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.prdmanage.common.OaExpectedDate;
import com.prdmanage.module.issue.OaIssueTitle;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;

public record ReviewOaEvidence(String node, LocalDate appliedOn, LocalDate planOn, Instant completedAt,
                               String completionField, String quality) {
    private record Rules(String working, Set<String> done, String plan, String completion) {}
    private static final Map<String, Rules> RULES = Map.of(
        "COM04", new Rules("02任务确认与处理",Set.of("03检查确认"),"JIHUAWCRQ","TJRQ02"),
        "BSAL05", new Rules("06软件处理",Set.of("07软件归档","08到货验收"),"JIHRJDZRQ","TIJSJ"),
        "BSCM04", new Rules("04问题处理",Set.of("05归档确认"),"YUJWCRQ","SHIJWCRQ"),
        "SER01", new Rules("05D工程师处理",Set.of("06任务关闭"),"SHENQRQ","TJRQ05D"),
        "SER02", new Rules("05工程师现场处理",Set.of("08任务关闭审批"),"SHENQRQ","TJRQ05"));

    static Set<String> types() { return RULES.keySet(); }

    private static final Pattern NODE_GAP = Pattern.compile("^([0-9]{2}D?)\\h+(?=\\p{IsHan})");

    // Normalize only the code/name boundary. Retain the original value for the evidence drawer.
    private static String canonical(String type, String node) {
        String text = NODE_GAP.matcher(node).replaceFirst("$1");
        return "SER01".equals(type) && "05D工程师处理（图书）".equals(text) ? "05D工程师处理" : text;
    }

    // Reinterpret only old unassigned observations. Never repair a conflict or invent a submission time.
    public static String effectiveQuality(String type, String node, String quality) {
        if (!"UNASSIGNED".equals(quality) || node==null || !RULES.containsKey(type)) return quality;
        String code = canonical(type,node);
        Rules rules = RULES.get(type);
        if (rules.working().equals(code)) return "WORKING";
        return "00结束".equals(code) || rules.done().contains(code) ? "DONE" : quality;
    }

    static boolean expectedWorkflow(String type) {
        return "SER01".equals(type) || "SER02".equals(type);
    }

    static LocalDate legacyPlan(LocalDate applied) {
        return applied==null || applied.isAfter(LocalDate.of(9999,12,24)) ? null : applied.plusDays(7);
    }

    /** Historical parser for facts recorded before a date basis was available. */
    public static ReviewOaEvidence parse(String type, ArrayNode rows) {
        return parse(type,rows,null);
    }

    static ReviewOaEvidence parse(String type,ArrayNode rows,OaExpectedDate expected) {
        Rules rules = Objects.requireNonNull(RULES.get(type));
        var fields = new TreeMap<String,Set<String>>(String.CASE_INSENSITIVE_ORDER);
        for (JsonNode row : rows) row.fields().forEachRemaining(f -> {
            String value = f.getValue().asText("").strip();
            if (!value.isEmpty()) fields.computeIfAbsent(f.getKey(),k->new TreeSet<>()).add(value);
        });
        var nodes = fields.getOrDefault("NODENAME",Set.of());
        boolean conflictingNodes = nodes.stream().map(n -> canonical(type,n)).distinct().limit(2).count()>1;
        String node = conflictingNodes ? null : nodes.stream().findFirst().orElse(null);
        String quality;
        if (node == null || node.length()>512) {
            quality = "MISSING_NODE";
            node = null;
        } else quality = effectiveQuality(type,node,"UNASSIGNED");
        // A disagreement in the application date remains an independent source conflict.
        if (conflictingNodes || conflict(fields,rules.plan())
                || "DONE".equals(quality) && conflict(fields,rules.completion())) quality = "CONFLICT";
        var applied = day(instant(value(fields,"SHENQRQ")));
        LocalDate planned = expected!=null ? expected.date()
                : expectedWorkflow(type) ? legacyPlan(applied) : day(instant(value(fields,rules.plan())));
        var completed = "DONE".equals(quality) ? instant(value(fields,rules.completion())) : null;
        return new ReviewOaEvidence(node, applied, planned, completed, rules.completion(), quality);
    }

    private static String value(Map<String,Set<String>> fields, String name) {
        Set<String> values = fields.get(name);
        return values != null && values.size()==1 ? values.iterator().next() : null;
    }
    private static boolean conflict(Map<String,Set<String>> fields, String name) {
        return fields.getOrDefault(name,Set.of()).size()>1;
    }

    private static Instant instant(String raw) {
        if (raw==null) return null;
        try {
            String text = raw.replace('/','-').replace(' ','T');
            Instant result;
            if (text.length()==10) result = LocalDate.parse(text).atStartOfDay(BUSINESS_ZONE).toInstant();
            else {
                try { result = OffsetDateTime.parse(text).toInstant(); }
                catch (DateTimeParseException e) {
                    result = LocalDateTime.parse(text).atZone(BUSINESS_ZONE).toInstant();
                }
            }
            int year = result.atOffset(ZoneOffset.UTC).getYear();
            return year < 1000 || year > 9999 ? null : result;
        } catch (DateTimeException e) { return null; }
    }

    static LocalDate day(Instant time) { return time==null ? null : time.atZone(BUSINESS_ZONE).toLocalDate(); }
    public LocalDate completedOn() { return day(completedAt); }

    static String title(String type, String key, ArrayNode rows) {
        String field = switch (type) {
            case "COM04" -> "RENWUMC";
            case "BSAL05" -> "RUANJSSNR";
            case "SER01" -> "KEFXQMS";
            case "SER02" -> "KEHXQMS";
            case "BSCM04" -> "XIANGXMS";
            default -> throw ReviewErrors.invalid("未知 OA 流程");
        };
        var titles = new TreeSet<String>();
        for (JsonNode row : rows) row.fields().forEachRemaining(f -> {
            if (field.equalsIgnoreCase(f.getKey()) && f.getValue().isTextual()) {
                String text = OaIssueTitle.fromDescription(f.getValue().textValue(),key);
                if (!text.equals("OA "+key) && !text.equals(key)) titles.add(text);
            }
        });
        return titles.size()==1 ? titles.first() : null;
    }

    String digest(long sourceId, List<Long> owners, String title, String expectedState) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            String values = (expectedState==null ? "" : "expected="+expectedState+"|")+sourceId+"|"+this+"|"+owners
                    +(title==null ? "" : "|"+title);
            return HexFormat.of().formatHex(sha.digest(values.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
