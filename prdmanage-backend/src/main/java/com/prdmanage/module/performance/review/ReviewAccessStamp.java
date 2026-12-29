package com.prdmanage.module.performance.review;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectScopePolicy.SqlScope;
import com.prdmanage.module.performance.PerformanceEvaluationRules;
import com.prdmanage.module.system.permission.PermissionService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Component;

/** Cache invalidation token only. Every operation authorizes independently. */
@Component
public class ReviewAccessStamp {
    private final ReviewAccessPolicy access;
    private final ReviewAccessMapper mapper;
    private final ReviewAdjustmentAccess adjustments;
    private final ReviewAssignmentMapper assignments;
    private final PermissionService permissions;
    private final ReviewTypes dates;

    public ReviewAccessStamp(ReviewAccessPolicy access,ReviewAccessMapper mapper,ReviewAdjustmentAccess adjustments,
                             ReviewAssignmentMapper assignments,PermissionService permissions,ReviewTypes dates) {
        this.access=access;
        this.mapper=mapper;
        this.adjustments=adjustments;
        this.assignments=assignments;
        this.permissions=permissions;
        this.dates=dates;
    }

    record Stamps(String current,String previous) {}

    Stamps require(CurrentUser actor,LocalDate month,ReviewPeriodMapper.Cutover cut,long revision,Long previous) {
        boolean review=access.enabled(actor,cut) && permissions.hasAction(actor,"PERFORMANCE","VIEW");
        boolean adjust=cut.active() && !month.isBefore(cut.activationMonth()) && access.canViewAdjustments(actor);
        if (!review && !adjust) throw ReviewErrors.denied();
        var snapshot=new ArrayList<Object>();
        snapshot.add(actor.id());
        snapshot.add(actor.systemAdmin());
        snapshot.add(month);
        snapshot.add(assignments.roleAt(actor.id(),dates.current()));
        snapshot.add(access.originalAdjustmentView(actor));
        snapshot.add(cut.state());
        snapshot.add(cut.activationMonth());
        boolean pending=access.rolePending(month);
        snapshot.add(pending);
        boolean check=access.checkAssignment(month,pending);
        var modules=Set.of("PERFORMANCE","PERFORMANCE_ADJUSTMENT","RD_TASK","ISSUE","PRESALES_SUPPORT");
        permissions.effectiveMatrix(actor.id(),actor.systemAdmin()).stream()
                .filter(row->modules.contains(row.moduleCode()))
                .sorted(Comparator.comparing(PermissionService.MatrixRow::moduleCode))
                .forEach(row->{
                    snapshot.add(row.moduleCode());
                    snapshot.add(row.menuVisible());
                    snapshot.add(new TreeSet<>(row.actions()));
                    snapshot.add(row.scopeCode());
                });
        if (review) {
            snapshot.add(access.actions(actor));
            snapshot.add(mapper.authorizedRoster(month,PerformanceEvaluationRules.peopleScope(permissions,actor,"PERFORMANCE","u"),check));
        }
        SqlScope limited=null;
        if (adjust) {
            var scope=adjustments.scope(actor,month);
            snapshot.add(mapper.authorizedRoster(month,scope.people(),check));
            snapshot.add(mapper.authorizedRoster(month,scope.originalPeople(),check));
            if (!scope.fullTotal()) limited=scope.originalSources();
        } else if (review) {
            var sources=adjustments.originalAccess(actor);
            if (!sources.support() || !sources.rd()) limited=sources.predicate();
        }
        // Re-evaluate the old input set under today's grants, including history. New tasks
        // need a fresh baseline, but must not invalidate a draft on their own.
        String prior=null;
        if (limited!=null) {
            if (previous!=null && previous>0 && previous<revision) {
                snapshot.add(mapper.authorizedSources(month,limited,previous));
                prior=digest(snapshot);
                snapshot.remove(snapshot.size()-1);
            }
            snapshot.add(mapper.authorizedSources(month,limited,revision));
        }
        return new Stamps(digest(snapshot),prior);
    }

    private static String digest(List<Object> snapshot) {
        try {
            byte[] hash=MessageDigest.getInstance("SHA-256").digest(snapshot.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch(java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
