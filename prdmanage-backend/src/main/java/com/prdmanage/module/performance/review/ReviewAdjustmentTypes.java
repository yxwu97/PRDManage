package com.prdmanage.module.performance.review;

import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.system.SystemChecks;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ReviewAdjustmentTypes {
    private ReviewAdjustmentTypes() {}

    static final List<String> INDICATORS = List.of("SUPPORT","RD","STANDARD","TRAINING","CUSTOMER","MANAGEMENT","PROPOSAL");
    static final Set<String> FLOWS = Set.of("COM04","SER01","BSAL05","BSCM04","SER02");

    static boolean automatic(String key) {
        return "SUPPORT".equals(key) || "RD".equals(key);
    }

    static String indicator(String value, boolean required) {
        if (value == null && !required) return null;
        if (value == null || !INDICATORS.contains(value)) throw ReviewErrors.invalid("调整类型无效");
        return value;
    }

    static Long number(String value, boolean required) {
        if (value == null && !required) return null;
        if (value != null && value.matches("[1-9][0-9]{0,18}")) {
            try { return Long.valueOf(value); } catch (NumberFormatException ignored) { }
        }
        throw ReviewErrors.invalid("标识或发布版本无效");
    }

    public record Query(String indicator,String userId,String q,String revision,Integer pageNum,Integer pageSize) {
        Filter filter() {
            String query = q == null ? "" : q.strip();
            if (query.length() > 120) throw ReviewErrors.invalid("查询条件不能超过120个字符");
            return new Filter(ReviewAdjustmentTypes.indicator(indicator,false), number(userId,false), query,
                    number(revision,false), SystemChecks.page(pageNum==null?1:pageNum,pageSize==null?10:pageSize));
        }
    }

    record Filter(String indicator,Long userId,String q,Long revision,SystemChecks.Page paging) {}

    public record Location(String inputId,String sourceType,String sourceKey,String eventKey,String changeId,
                           String batchRevision) {
        Locator validate(String key,boolean history) {
            boolean source = sourceType!=null || sourceKey!=null;
            int count = (inputId!=null?1:0)+(source?1:0)+(eventKey!=null?1:0)+(changeId!=null?1:0)
                    +(batchRevision!=null?1:0);
            if (count>1 || count==0 && !history) throw ReviewErrors.invalid("请选择一种调整记录标识");
            if (batchRevision!=null && (!history || automatic(key)))
                throw ReviewErrors.invalid("仅人工事项历史支持按批次查询");
            if (source && (sourceType==null || sourceKey==null || sourceKey.isBlank() || sourceKey.length()>160
                    || ("SUPPORT".equals(key) ? !FLOWS.contains(sourceType) : !"RD_TASK".equals(sourceType))))
                throw ReviewErrors.invalid("来源标识无效");
            if (source && "RD".equals(key)) number(sourceKey,true);
            if (eventKey!=null && (automatic(key) || eventKey.isBlank() || eventKey.length()>128)
                    || (inputId!=null || source) && !automatic(key))
                throw ReviewErrors.invalid("调整类型与记录标识不匹配");
            return new Locator(number(inputId,false),sourceType,sourceKey,eventKey,number(changeId,false),
                    number(batchRevision,false));
        }
    }

    record Locator(Long inputId,String sourceType,String sourceKey,String eventKey,Long changeId,Long batchRevision) {}

    record Scope(SqlScope people,SqlScope sources,SqlScope originalPeople,SqlScope originalSources,
                 Writer writer,boolean fullSupport,boolean fullRd,
                 boolean canSupport,boolean canRd) {
        boolean fullScore(String key) {
            return "SUPPORT".equals(key) ? fullSupport : !"RD".equals(key) || fullRd;
        }
        boolean fullTotal() { return fullSupport && fullRd; }
    }

    record Writer(long actor,boolean admin,String memberRole,boolean rolePending,boolean checkAssignment) {
        boolean includes(long user,String role) {
            return role!=null && ReviewTemplates.NAMES.containsKey(role)
                    && (admin || user!=actor && role.equals(memberRole));
        }
    }

    public record Context(String currentMonth,String cutoverState,String activationMonth,
                          String legacyLastMonth,boolean canViewMonthly,boolean canViewLegacy,String legacyAccessStamp) {}

    public record Listing(String month,LocalDate cutoffDate,String revision,String periodVersion,String ruleVersion,
                          String periodState,String availability,String emptyReason,List<String> allowedCreates,
                          PageResult<Map<String,Object>> page,String serverMonth,ReviewRefreshTypes.Live live,String accessStamp,
                          boolean roleRefreshPending) {
        static Listing empty(LocalDate month,String state,SystemChecks.Page page,String serverMonth,ReviewRefreshTypes.Live live,
                             boolean roleRefreshPending) {
            return new Listing(YearMonth.from(month).toString(),null,null,null,null,null,state,null,List.of(),
                    new PageResult<>(List.of(),0,page.number(),page.size()),serverMonth,live,null,roleRefreshPending);
        }
    }
}
