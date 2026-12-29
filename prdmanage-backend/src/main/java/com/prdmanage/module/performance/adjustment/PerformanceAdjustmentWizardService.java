package com.prdmanage.module.performance.adjustment;

import static com.prdmanage.module.performance.adjustment.PerformanceAdjustmentTypes.*;

import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.performance.PerformanceEvaluationRules.AssessmentPeriod;
import com.prdmanage.module.performance.adjustment.PerformanceAdjustmentWizardMapper.BusinessInfo;
import com.prdmanage.module.system.SystemChecks;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class PerformanceAdjustmentWizardService {
    private static final BigDecimal ZERO_SCORE = new BigDecimal("0.0");
    private final PerformanceAdjustmentWizardMapper mapper;
    private final PerformanceAdjustmentMapper adjustments;
    private final PerformanceAdjustmentService access;
    private final BusinessClock clock;

    PerformanceAdjustmentWizardService(PerformanceAdjustmentWizardMapper mapper, PerformanceAdjustmentMapper adjustments,
                                       PerformanceAdjustmentService access, BusinessClock clock) {
        this.mapper = mapper;
        this.adjustments = adjustments;
        this.access = access;
        this.clock = clock;
    }

    public UserMonthAdjustments userMonth(CurrentUser actor, String month, long userId, int pageNum, int pageSize) {
        requirePerson(actor, userId);
        var today = clock.businessDate();
        var period = period(month, today);
        var page = SystemChecks.page(pageNum, pageSize);
        var total = mapper.userMonth(period.compactMonth(), userId);
        var items = page.offset() < total.totalCount()
                ? adjustments.userMonthRows(period.compactMonth(), userId, access.businessScopes(actor), today, page)
                : List.<AdjustmentRow>of();
        var rows = new PageResult<>(items, total.totalCount(), pageNum, pageSize);
        return new UserMonthAdjustments(period.month(), userId, total.score(), total.totalCount(), rows);
    }

    public PageResult<WizardCandidate> candidates(CurrentUser actor, WizardQuery query) {
        access.requireWizard();
        requirePerson(actor, query.userId());
        requireRelatedModule(query.moduleType());
        if (query.moduleType() == ModuleType.ISSUE && query.category() == CandidateCategory.ALL) {
            throw SystemChecks.field("category", "请选择涉及逾期扣分或本月完成的工单");
        }
        var period = period(query.assessmentMonth(), clock.businessDate());
        var page = SystemChecks.page(query.pageNum(), query.pageSize());
        return mapper.candidates(query, period, access.businessScope(actor, query.moduleType(), "target"), page);
    }

    public BusinessAdjustmentHistory businessHistory(CurrentUser actor, BusinessHistoryMode mode, ModuleType module,
                                                      long businessId, String month, String userId) {
        if (mode == BusinessHistoryMode.HISTORICAL) {
            if (month != null || userId != null) {
                throw SystemChecks.field("mode", "历史绩效调整按该业务的全部月份和人员汇总");
            }
            return historical(actor, module, businessId);
        }
        var today = clock.businessDate();
        var period = period(month, today);
        return currentMonth(actor, module, businessId, parsePersonId(userId), period, today);
    }

    private BusinessAdjustmentHistory historical(CurrentUser actor, ModuleType module, long businessId) {
        var business = readBusiness(actor, module, businessId);
        var totals = mapper.businessTotals(module, businessId);
        var items = adjustments.businessHistory(module, businessId, access.scope(actor), access.businessScopes(actor),
                clock.businessDate());
        return new BusinessAdjustmentHistory(BusinessHistoryMode.HISTORICAL, module, businessId, business.businessNo(),
                business.businessName(), totals.score(), totals.totalCount(), totals.totalCount() - items.size(), items);
    }

    private BusinessAdjustmentHistory currentMonth(CurrentUser actor, ModuleType module, long businessId, long userId,
                                                    AssessmentPeriod period, LocalDate today) {
        requirePerson(actor, userId);
        var business = readBusiness(actor, module, businessId);
        var key = new AdjustmentKey(period.compactMonth(), module, userId, businessId);
        var row = adjustments.findTuple(key, access.businessScopes(actor), today);
        var items = row.stream().toList();
        return new BusinessAdjustmentHistory(BusinessHistoryMode.CURRENT_MONTH, module, businessId, business.businessNo(),
                business.businessName(), row.map(AdjustmentRow::adjustmentScore).orElse(ZERO_SCORE), items.size(), 0, items);
    }

    public AdjustmentLookup lookup(CurrentUser actor, AdjustmentKey requested) {
        requirePerson(actor, requested.userId());
        var today = clock.businessDate();
        var period = period(requested.assessmentMonth(), today);
        var module = requested.moduleType();
        var business = lookupBusiness(actor, module, requested.businessId());
        var person = mapper.person(requested.userId());
        var key = new AdjustmentKey(period.compactMonth(), module, requested.userId(), requested.businessId());
        var existing = adjustments.findTuple(key, access.businessScopes(actor), today);
        var deduction = existing.map(AdjustmentRow::performanceDeduction).orElseGet(() -> deduction(key, period));
        return new AdjustmentLookup(period.month(), module, key.userId(), person.userName(), person.userNo(),
                key.businessId(), business.businessNo(), business.businessName(), deduction,
                existing.map(access::detail).orElse(null));
    }

    private BigDecimal deduction(AdjustmentKey key, AssessmentPeriod period) {
        return key.moduleType() == ModuleType.ISSUE
                ? mapper.issueDeduction(key.businessId(), key.userId(), period) : ZERO_SCORE;
    }

    private BusinessInfo lookupBusiness(CurrentUser actor, ModuleType module, Long id) {
        if (module == ModuleType.OTHER) {
            if (id != null) throw SystemChecks.field("businessId", "其他类无需关联业务");
            return new BusinessInfo(null, null);
        }
        if (id == null) throw SystemChecks.field("businessId", "请选择关联业务");
        return readBusiness(actor, module, id);
    }

    private BusinessInfo readBusiness(CurrentUser actor, ModuleType module, long id) {
        requireRelatedModule(module);
        access.requireReadableBusiness(actor, module, id);
        return mapper.business(module, id);
    }

    private void requirePerson(CurrentUser actor, long userId) {
        SqlScope scope = access.scope(actor);
        access.requirePersonInScope(userId, scope);
    }

    private static void requireRelatedModule(ModuleType module) {
        if (module == ModuleType.OTHER) throw SystemChecks.field("moduleType", "其他类无需关联业务");
    }

    private AssessmentPeriod period(String month, LocalDate today) {
        access.requireMonth(month,today);
        if (month == null) throw SystemChecks.field("assessmentMonth", "请选择考核月份");
        return AssessmentPeriod.of(month, today, "assessmentMonth");
    }

    private static long parsePersonId(String userId) {
        if (userId == null || !userId.matches("[1-9][0-9]{0,18}")) {
            throw SystemChecks.field("userId", "请选择考核人员");
        }
        try {
            return Long.parseLong(userId);
        } catch (NumberFormatException failure) {
            throw SystemChecks.field("userId", "考核人员 ID 超出范围");
        }
    }
}
