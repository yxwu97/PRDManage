package com.prdmanage.module.performance.adjustment;

import com.prdmanage.module.performance.review.LegacyPeriodPolicy;
import com.prdmanage.module.performance.review.LegacyReviewReader;
import com.prdmanage.module.performance.review.ReviewAdjustmentTypes.Context;

import static com.prdmanage.module.performance.PerformanceEvaluationRules.ADJUSTMENT_MODULE;
import static com.prdmanage.module.performance.PerformanceEvaluationRules.peopleScope;
import static com.prdmanage.module.performance.adjustment.PerformanceAdjustmentTypes.*;
import static com.prdmanage.module.file.UploadPurpose.PERF_ADJUSTMENT_ATTACHMENT;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.file.FileBindingService;
import com.prdmanage.module.performance.PerformanceEvaluationRules.AssessmentPeriod;
import com.prdmanage.module.performance.adjustment.PerformanceAdjustmentMapper.BusinessScopes;
import com.prdmanage.module.performance.adjustment.PerformanceAdjustmentMapper.LockedAdjustment;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.SystemChecks;
import com.prdmanage.module.system.permission.PermissionService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
class PerformanceAdjustmentService {
    private static final BigDecimal MAX_ADJUSTMENT = new BigDecimal("999.9");
    private static final SqlScope NO_BUSINESS = new SqlScope("1=0", Map.of());
    private final PerformanceAdjustmentMapper mapper;
    private final PermissionService permissions;
    private final ObjectAccessService access;
    private final FileBindingService files;
    private final OperationAudit audit;
    private final BusinessClock clock;
    private final LegacyPeriodPolicy policy;
    private final LegacyReviewReader history;

    PerformanceAdjustmentService(PerformanceAdjustmentMapper mapper, PermissionService permissions,
            ObjectAccessService access, FileBindingService files, OperationAudit audit, BusinessClock clock,
            LegacyPeriodPolicy policy, LegacyReviewReader history) {
        this.policy=policy;
        this.history=history;
        this.mapper = mapper;
        this.permissions = permissions;
        this.access = access;
        this.files = files;
        this.audit = audit;
        this.clock = clock;
    }

    public Context context(CurrentUser actor) {
        return policy.context(clock.businessDate(),actor,permissions.hasAction(actor,ADJUSTMENT_MODULE,"VIEW"),
                permissions.hasAction(actor,"PERFORMANCE","VIEW"));
    }

    public Context context(CurrentUser actor,String legacyMonth) {
        var base=context(actor);
        if (legacyMonth==null || !base.canViewLegacy() || !policy.active()) return base;
        var month=policy.resolve(legacyMonth,clock.businessDate()).compactMonth();
        var rows=mapper.legacyVisibility(month,scope(actor),businessScopes(actor));
        try {
            var digest=java.security.MessageDigest.getInstance("SHA-256");
            var stamp=java.util.HexFormat.of().formatHex(digest.digest(
                    (actor.id()+":"+month+":"+rows).getBytes(StandardCharsets.UTF_8)));
            return new Context(base.currentMonth(),base.cutoverState(),base.activationMonth(),base.legacyLastMonth(),
                    base.canViewMonthly(),true,stamp);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public PageResult<AdjustmentRow> list(CurrentUser actor, AdjustmentQuery query) {
        var today = clock.businessDate();
        var page = SystemChecks.page(query.pageNum(), query.pageSize());
        var month = SystemChecks.text(query.assessmentMonth());
        if (month != null && policy.active()) policy.resolve(month,today);
        return mapper.list(query, month == null ? null : compactMonth(month, today),
                scope(actor), businessScopes(actor), today, page);
    }

    public PageResult<ArchivePerson> people(CurrentUser actor, String assessmentMonth, Long userId,
                                            String q, int pageNum, int pageSize) {
        if (!permissions.hasAction(actor, ADJUSTMENT_MODULE, "VIEW")) throw forbidden();
        var month = policy.resolve(assessmentMonth, clock.businessDate()).compactMonth();
        return mapper.people(month, scope(actor), userId, q, SystemChecks.page(pageNum, pageSize));
    }

    public AdjustmentDetail get(CurrentUser actor, long id) {
        return get(actor, id, scope(actor), clock.businessDate());
    }

    public PageResult<BusinessOption> businessOptions(CurrentUser actor, ModuleType moduleType, String q,
                                                      Long businessId, int pageNum, int pageSize) {
        if (moduleType == ModuleType.OTHER) {
            throw SystemChecks.field("moduleType", "其他类无需关联业务");
        }
        var page = SystemChecks.page(pageNum, pageSize);
        if (!canViewBusiness(actor, moduleType)) return new PageResult<>(List.of(), 0, pageNum, pageSize);
        return mapper.options(moduleType, access.scope(actor, moduleType.targetType, "target"), q, businessId, page);
    }

    @Transactional
    public AdjustmentDetail create(CurrentUser actor, AdjustmentWrite input) {
        policy.lockWritable();
        var today = clock.businessDate();
        var scope = scope(actor);
        var data = validate(actor, input, scope, today);
        long id;
        try {
            id = mapper.insert(data, actor.id(), today, clock.utcDateTime());
        } catch (DuplicateKeyException failure) {
            throw duplicateOrOriginal(failure);
        }
        replaceAttachments(actor, id, data.attachmentFileIds());
        audit.record(actor.id(), ADJUSTMENT_MODULE, id, "CREATE");
        return get(actor, id, scope, today);
    }

    @Transactional
    public AdjustmentDetail update(CurrentUser actor, long id, AdjustmentWrite input) {
        policy.lockWritable();
        var today = clock.businessDate();
        var scope = scope(actor);
        var current = lockInScope(id, scope);
        var data = validate(actor, input, scope, today);
        SystemChecks.version(current.version(), input.version());
        try {
            requireUpdated(mapper.updateWithVersion(id, data, actor.id(), today, clock.utcDateTime()));
        } catch (DuplicateKeyException failure) {
            throw duplicateOrOriginal(failure);
        }
        replaceAttachments(actor, id, data.attachmentFileIds());
        audit.record(actor.id(), ADJUSTMENT_MODULE, id, "UPDATE");
        return get(actor, id, scope, today);
    }

    @Transactional
    public void delete(CurrentUser actor, long id, long version) {
        policy.lockWritable();
        var current = lockInScope(id, scope(actor));
        SystemChecks.version(current.version(), version);
        access.requireNoCollaborationDependency(target(id));
        replaceAttachments(actor, id, List.of());
        requireUpdated(mapper.deleteWithVersion(id, version));
        audit.record(actor.id(), ADJUSTMENT_MODULE, id, "DELETE");
    }

    private AdjustmentDetail get(CurrentUser actor, long id, SqlScope scope, LocalDate today) {
        return detail(mapper.get(id, scope, businessScopes(actor), today).orElseThrow(SystemChecks::notFound));
    }

    AdjustmentDetail detail(AdjustmentRow row) {
        return new AdjustmentDetail(row, mapper.attachments(row.id()));
    }

    private void replaceAttachments(CurrentUser actor, long id, List<Long> ids) {
        if (ids != null) files.replace(actor, target(id), Map.of(PERF_ADJUSTMENT_ATTACHMENT, ids));
    }

    private static ObjectKey target(long id) {
        return new ObjectKey(TargetType.PERFORMANCE_ADJUSTMENT, id);
    }

    private LockedAdjustment lockInScope(long id, SqlScope scope) {
        var current = mapper.lock(id).orElseThrow(SystemChecks::notFound);
        if (mapper.personInScope(current.userId(), scope).isEmpty()) throw SystemChecks.notFound();
        return current;
    }

    private AdjustmentWrite validate(CurrentUser actor, AdjustmentWrite input, SqlScope scope, LocalDate today) {
        var month = compactMonth(input.assessmentMonth(), today);
        var score = score(input.adjustmentScore());
        var description = SystemChecks.text(input.description());
        if (description == null || description.getBytes(StandardCharsets.UTF_8).length > 65_535) {
            throw SystemChecks.field("description", "请输入调整说明，长度不能超过 65535 字节");
        }
        var enabled = requirePersonInScope(input.userId(), scope);
        requireBusinessAndOwner(actor, input, enabled);
        return new AdjustmentWrite(month, input.moduleType(), input.businessId(), input.userId(), score,
                description, input.version(), input.attachmentFileIds());
    }

    private void requireBusinessAndOwner(CurrentUser actor, AdjustmentWrite input, boolean enabled) {
        var module = input.moduleType();
        var businessId = input.businessId();
        if (module == ModuleType.OTHER) {
            if (businessId != null) throw SystemChecks.field("businessId", "其他类无需关联业务");
            return;
        }
        if (businessId == null) throw SystemChecks.field("businessId", "请选择关联业务");
        requireReadableBusiness(actor, module, businessId);
        if (module == ModuleType.RD_PROJECT) return;
        var owners = mapper.owners(module, businessId);
        if (owners.isEmpty() && !enabled) throw SystemChecks.field("userId", "请选择启用人员");
        if (!owners.isEmpty() && owners.stream().noneMatch(owner -> owner.userId() == input.userId())) {
            throw SystemChecks.field("userId", "请选择该业务的责任人");
        }
    }

    boolean requirePersonInScope(long userId, SqlScope scope) {
        return mapper.personInScope(userId, scope).orElseThrow(PerformanceAdjustmentService::forbidden);
    }

    void requireReadableBusiness(CurrentUser actor, ModuleType module, long businessId) {
        if (!canViewBusiness(actor, module) || (policy.active()
                && !history.previouslyVisible(actor,module.name(),businessId))) throw SystemChecks.notFound();
        access.requireReadable(actor, new ObjectKey(module.targetType, businessId));
    }

    private boolean canViewBusiness(CurrentUser actor, ModuleType module) {
        return permissions.hasAction(actor, module.name(), "VIEW");
    }

    BusinessScopes businessScopes(CurrentUser actor) {
        return new BusinessScopes(businessScope(actor, ModuleType.ISSUE, "i"),
                businessScope(actor, ModuleType.PRESALES_SUPPORT, "s"), businessScope(actor, ModuleType.RD_PROJECT, "r"));
    }

    SqlScope businessScope(CurrentUser actor, ModuleType module, String alias) {
        if (!canViewBusiness(actor,module)) return NO_BUSINESS;
        var scope = access.scope(actor,module.targetType,alias);
        if (!policy.active()) return scope;
        return history.intersect(actor,module.name(),"t_" + module.name().toLowerCase(java.util.Locale.ROOT),alias,scope);
    }

    SqlScope scope(CurrentUser actor) {
        var scope = peopleScope(permissions, actor, ADJUSTMENT_MODULE, "u");
        return policy.active() ? history.intersect(actor, ADJUSTMENT_MODULE, "t_user","u",scope) : scope;
    }

    void requireWizard() {
        policy.requireWritable();
    }

    void requireMonth(String month, LocalDate today) {
        if (policy.active()) policy.resolve(month,today);
    }

    private static String compactMonth(String value, LocalDate today) {
        if (value == null) throw SystemChecks.field("assessmentMonth", "请选择考核月份");
        return AssessmentPeriod.of(value, today, "assessmentMonth").compactMonth();
    }

    private static BigDecimal score(BigDecimal input) {
        if (input == null || input.signum() == 0 || input.abs().compareTo(MAX_ADJUSTMENT) > 0) {
            throw invalidScore();
        }
        var normalized = input.stripTrailingZeros();
        if (normalized.scale() > 1) throw invalidScore();
        return normalized.setScale(1);
    }

    private static ApiException invalidScore() {
        return SystemChecks.field("adjustmentScore", "调整分值须为 -999.9 到 999.9 之间非零且最多一位小数");
    }

    private static ApiException forbidden() {
        return new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "该人员不在绩效调整数据范围内");
    }

    private static RuntimeException duplicateOrOriginal(DuplicateKeyException failure) {
        if (!PerformanceAdjustmentMapper.fourTupleConflict(failure)) return failure;
        return new ApiException(HttpStatus.CONFLICT, "DUPLICATE_PERFORMANCE_ADJUSTMENT",
                "该人员在所选考核月份、考核模块及业务事项下已存在绩效调整记录，请刷新后修改原记录");
    }

    private static void requireUpdated(int count) {
        if (count != 1) {
            throw new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "记录已更新，请重新读取");
        }
    }
}
