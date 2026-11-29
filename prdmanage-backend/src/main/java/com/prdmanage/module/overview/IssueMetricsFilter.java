package com.prdmanage.module.overview;

import static com.prdmanage.module.overview.OverviewTypes.*;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.core.convert.ConversionException;
import org.springframework.core.convert.support.DefaultConversionService;

record IssueMetricsFilter(List<Long> ownerIds, boolean includeTotal, boolean unassigned, boolean includeInactive,
                          boolean legacyOwner) {
    static ProjectQuery project(IssueMetricsQuery input) {
        var conversion = DefaultConversionService.getSharedInstance();
        try {
            return new ProjectQuery(conversion.convert(input.projectType(), ProjectType.class),
                    conversion.convert(input.projectId(), Long.class));
        } catch (ConversionException error) {
            throw OverviewQuery.invalid("项目类型或 ID 无效");
        }
    }

    static IssueMetricsFilter parse(IssueMetricsQuery input) {
        boolean multiple = input.ownerIds() != null || input.includeTotal() != null;
        boolean includeInactive = bool(input.includeInactive(), "includeInactive");
        if (input.ownerId() != null) {
            if (multiple || input.unassigned() != null) {
                throw OverviewQuery.invalid("ownerId 不可与 unassigned、ownerIds 或 includeTotal 同时提供");
            }
            return new IssueMetricsFilter(List.of(parseId(input.ownerId())), false, false, includeInactive, true);
        }
        if (!multiple) {
            if (input.unassigned() != null && !"true".equals(input.unassigned())) {
                throw OverviewQuery.invalid("unassigned 须为 true");
            }
            boolean unassigned = input.unassigned() != null;
            return new IssueMetricsFilter(List.of(), !unassigned, unassigned, includeInactive, false);
        }
        boolean includeTotal = bool(input.includeTotal(), "includeTotal");
        boolean unassigned = bool(input.unassigned(), "unassigned");
        List<Long> ids = parseOwnerIds(input.ownerIds());
        if (!includeTotal && !unassigned && ids.isEmpty()) {
            throw OverviewQuery.invalid("至少选择总数、未分派或一名负责人");
        }
        return new IssueMetricsFilter(ids, includeTotal, unassigned, includeInactive, false);
    }

    private static List<Long> parseOwnerIds(List<String> values) {
        if (values == null) return List.of();
        Set<Long> ids = new LinkedHashSet<>();
        for (String value : values) {
            ids.add(parseId(value));
            if (ids.size() > 20) throw OverviewQuery.invalid("最多选择 20 名负责人");
        }
        return List.copyOf(ids);
    }

    private static long parseId(String value) {
        if (value.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException error) {
                throw OverviewQuery.invalid("负责人 ID 超出范围");
            }
        }
        throw OverviewQuery.invalid("负责人 ID 须为正十进制字符串");
    }

    private static boolean bool(String value, String key) {
        if (value == null || "false".equals(value)) return false;
        if ("true".equals(value)) return true;
        throw OverviewQuery.invalid(key + " 须为 true 或 false");
    }
}
