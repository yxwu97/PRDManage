package com.prdmanage.module.issue;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.sequence.NumberSequenceService;
import com.prdmanage.module.sequence.SequenceKey;
import com.prdmanage.module.system.OperationAudit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class OaIssueSourceService {
    private final IssueService issues;
    private final IssueMapper mapper;
    private final OaIssueSourceMapper sources;
    private final NumberSequenceService numbers;
    private final OperationAudit audit;
    private final TransactionTemplate writes;

    OaIssueSourceService(IssueService issues, IssueMapper mapper, OaIssueSourceMapper sources,
                         NumberSequenceService numbers, OperationAudit audit, TransactionTemplate tx) {
        this.issues = issues;
        this.mapper = mapper;
        this.sources = sources;
        this.numbers = numbers;
        this.audit = audit;
        writes = new TransactionTemplate(tx.getTransactionManager());
        writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Transactional(readOnly = true)
    public OaIssueSourceMapper.View get(CurrentUser actor, long id) {
        issues.requireReadable(actor, id);
        return sources.view(id).orElse(null);
    }

    OaIssueSourceMapper.View acknowledge(CurrentUser actor, long id, String hash) {
        return writes.execute(tx -> {
            issues.requireReadable(actor, id);
            mapper.read(id, true).orElseThrow(IssueChecks::notFound);
            var source = required(id);
            if (!source.contentHash().equals(hash)) {
                throw new ApiException(HttpStatus.CONFLICT, "OA_SOURCE_CHANGED", "来源已更新，请重新核对");
            }
            if (source.pendingReasons().contains("CONFLICT")) {
                sources.acknowledge(id, hash);
                audit.record(actor.id(), "ISSUE", id, "OA_ACKNOWLEDGE");
            }
            return required(id);
        });
    }

    OaIssueSourceMapper.View customer(CurrentUser actor, long id, long version, String original) {
        issues.requireReadable(actor, id);
        String normalized = OaIssueBatch.customerName(original);
        if (normalized.codePointCount(0, normalized.length()) > 768) {
            throw IssueChecks.field("customerName", "客户名称不能超过 768 字符");
        }
        String number = !normalized.isEmpty() && sources.customer(normalized) == null
                ? numbers.next(SequenceKey.CUSTOMER) : null;
        return writes.execute(tx -> {
            var issue = issues.locked(id, version);
            if (issue.status() == IssueTypes.Status.RESOLVED || issue.status() == IssueTypes.Status.CLOSED) {
                throw IssueChecks.invalidTransition("当前状态下工单只读");
            }
            required(id);
            Long customer = normalized.isEmpty() ? null : sources.ensureCustomer(original, number);
            sources.confirmCustomer(id, customer);
            audit.record(actor.id(), "ISSUE", id, "OA_CUSTOMER");
            return required(id);
        });
    }

    private OaIssueSourceMapper.View required(long id) {
        return sources.view(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "OA_SOURCE_NOT_FOUND", "工单没有 OA 来源"));
    }
}
