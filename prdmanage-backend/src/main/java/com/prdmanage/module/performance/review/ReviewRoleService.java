package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.*;
import com.prdmanage.module.performance.review.ReviewAssignmentMapper.Baseline;
import com.prdmanage.module.performance.review.ReviewRoleMapper.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class ReviewRoleService {
    private final ReviewRoleMapper mapper;
    private final ReviewPeriodMapper periods;
    private final ReviewAccessPolicy access;
    private final ReviewTypes dates;
    private final ReviewWriteGuard guard;
    private final ReviewAssignmentMapper assignments;
    private final ReviewRefreshMapper refresh;
    private final ObjectMapper json;

    public ReviewRoleService(ReviewRoleMapper mapper,ReviewPeriodMapper periods,ReviewAccessPolicy access,
            ReviewTypes dates,ReviewWriteGuard guard,ReviewAssignmentMapper assignments,
            ReviewRefreshMapper refresh,ObjectMapper json) {
        this.mapper=mapper; this.periods=periods; this.access=access; this.dates=dates;
        this.guard=guard; this.assignments=assignments; this.refresh=refresh; this.json=json;
    }

    public record Change(String userId,String roleCode,String version) {}

    // Omitting the absent context preserves the exact pre-upgrade digest for successful retries.
    public record Assignment(String requestId,List<Change> changes,
                             @JsonInclude(JsonInclude.Include.NON_NULL) EditContext editContext) {
        public Assignment(String requestId,List<Change> changes) { this(requestId,changes,null); }
    }

    // Retain legacy JSON field names. Old receipts describe scheduled decisions, never current writes.
    private record Receipt(String userId,String current,String next,String month,String version,
                           String mode,String cutoverVersion,String futureMonth,String futureRoleCode) {
        Receipt(Member row) {
            this(row.userId(),row.roleCode(),row.nextRoleCode(),row.effectiveMonth(),
                    row.version(),row.mode(),row.cutoverVersion(),row.futureMonth(),row.futureRoleCode());
        }
        Member display(String name) {
            return new Member(userId,name,current,next,month,version,
                    mode==null?"READ_ONLY":mode,cutoverVersion,futureMonth,futureRoleCode);
        }
    }

    public List<Map<String,String>> catalog(CurrentUser actor) {
        access.admin(actor);
        return assignments.catalog().stream().map(role->Map.of(
                "code",role.code(),"name",role.name(),"department",role.department(),
                "template",ReviewTemplates.NAMES.get(role.templateCode()),
                "scopeKind",role.code().endsWith("LEAD")?"GROUP":"SELF")).toList();
    }

    private EditContext context(ReviewPeriodMapper.Cutover cut,LocalDate today,LocalDate requested) {
        boolean current=today.equals(requested);
        boolean preset=current && (!cut.active() || today.isBefore(cut.activationMonth()));
        String mode=!current?"READ_ONLY":preset?"PRESET":"CURRENT";
        return new EditContext(mode,ReviewRoleMapper.month(preset?cut.activationMonth():requested),
                Long.toString(cut.version()));
    }

    @Transactional(readOnly=true)
    public PageResult<Member> members(CurrentUser actor,String month,String role,String q,Long id,int page,int size) {
        access.admin(actor);
        if (id!=null && id<=0) throw ReviewErrors.invalid("人员编号无效");
        if (role!=null && !role.isBlank() && !"UNASSIGNED".equals(role) && !ReviewTemplates.NAMES.containsKey(role))
            throw ReviewErrors.invalid("绩效角色无效");
        var cut=periods.cutover();
        LocalDate today=dates.current();
        LocalDate requested=month==null?today:dates.month(month);
        var context=context(cut,today,requested);
        LocalDate lookup=context.preset() && cut.activationMonth()!=null?cut.activationMonth():requested;
        return mapper.page(lookup,context,role,q,id,page,size);
    }

    @Transactional(readOnly=true)
    public PageResult<History> changes(CurrentUser actor,Long user,String month,int page,int size) {
        access.admin(actor);
        if (user==null || user<=0) throw ReviewErrors.invalid("请指定要查看的人员");
        if (assignments.names(Set.of(user)).isEmpty()) throw ReviewErrors.missing();
        return mapper.history(user,month==null?null:dates.month(month),page,size);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public List<Member> assign(CurrentUser actor, Assignment command) {
        access.admin(actor);
        var sorted=validate(command);
        var result=guard.once(actor,"ROLE_ASSIGN","members",command.requestId(),command,()->save(actor,command,sorted));
        List<Receipt> receipts=json.convertValue(result,new TypeReference<List<Receipt>>(){});
        var names=assignments.names(sorted.keySet());
        return receipts.stream().map(v->v.display(names.get(Long.valueOf(v.userId())))).toList();
    }

    private TreeMap<Long,Change> validate(Assignment command) {
        if (command==null || command.changes()==null || command.changes().isEmpty() || command.changes().size()>100)
            throw ReviewErrors.invalid("请选择 1 至 100 人");
        var sorted = new TreeMap<Long,Change>();
        for (Change c:command.changes()) {
            if (c==null || c.userId()==null || !c.userId().matches("[1-9][0-9]{0,18}")
                    || c.roleCode()!=null && !ReviewTemplates.NAMES.containsKey(c.roleCode()))
                throw ReviewErrors.invalid("人员或角色无效");
            checkVersion(c.version());
            try {
                if (sorted.put(Long.valueOf(c.userId()),c)!=null) throw ReviewErrors.invalid("每人仅限一个角色");
            } catch (NumberFormatException ex) { throw ReviewErrors.invalid("人员编号无效"); }
        }
        var edit=command.editContext();
        if (edit!=null) {
            if (edit.mode()==null || !Set.of("CURRENT","PRESET","READ_ONLY").contains(edit.mode()))
                throw ReviewErrors.invalid("编辑模式无效");
            if (edit.effectiveMonth()!=null) dates.month(edit.effectiveMonth());
            checkVersion(edit.cutoverVersion());
        }
        return sorted;
    }

    private static void checkVersion(String version) {
        if (version==null || !version.matches("0|[1-9][0-9]{0,18}")) throw ReviewErrors.invalid("版本号无效");
        try { Long.parseLong(version); }
        catch (NumberFormatException e) { throw ReviewErrors.invalid("版本号无效"); }
    }

    private List<Receipt> save(CurrentUser actor,Assignment command,TreeMap<Long,Change> changes) {
        var cut=periods.lockCutover();
        var today=dates.current();
        var edit=context(cut,today,today);
        if (!edit.equals(command.editContext())) throw ReviewErrors.conflict("编辑依据已变更，请刷新后重新选择");
        LocalDate effective=edit.preset() && cut.activationMonth()!=null?cut.activationMonth():today;
        periods.lock(effective);
        var users=assignments.lockUsers(changes.keySet());
        if (users.size()!=changes.size()) throw ReviewErrors.missing();
        var baselines=assignments.lockAssignments(changes.keySet(),effective);
        requireMonth(today);
        for (long user:users) {
            long version=baselines.getOrDefault(user,Baseline.EMPTY).version();
            if (!Long.toString(version).equals(changes.get(user).version()))
                throw ReviewErrors.conflict("人员角色已更新，请刷新后重新选择");
        }
        var result=new ArrayList<Receipt>();
        boolean changed=false;
        for (long user:users) {
            var prior=baselines.getOrDefault(user,Baseline.EMPTY);
            String role=changes.get(user).roleCode();
            long version=prior.version();
            if (!Objects.equals(role,prior.role())) {
                version=Math.incrementExact(prior.maximum());
                assignments.save(user,effective,role,version,actor.id());
                mapper.append(user,effective,prior.role(),command.requestId(),edit.preset());
                changed=true;
            }
            result.add(new Receipt(ReviewRoleMapper.member(user,null,effective,role,version,
                    prior.futureMonth(),prior.futureRole(),edit)));
        }
        if (changed && !edit.preset()) refresh.markRoleChange(effective);
        requireMonth(today);
        // A receipt or audit write can itself block past midnight after assignment locks were taken.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void beforeCommit(boolean readOnly) { requireMonth(today); }
        });
        return result;
    }

    private void requireMonth(LocalDate expected) {
        if (!expected.equals(dates.current())) throw ReviewErrors.conflict("已跨月，请刷新后重新选择");
    }
}
