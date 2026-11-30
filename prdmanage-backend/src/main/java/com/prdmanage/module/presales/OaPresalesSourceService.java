package com.prdmanage.module.presales;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.integration.OaCustomerNames;
import com.prdmanage.module.issue.IssueChecks;
import com.prdmanage.module.issue.OaIssueReferences;
import com.prdmanage.module.issue.OaWorkflowClient;
import com.prdmanage.module.system.OperationAudit;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class OaPresalesSourceService {
    private final PresalesService service;
    private final PresalesMapper supports;
    private final PresalesRelations relations;
    private final OaPresalesSourceMapper sources;
    private final OaPresalesCustomers customers;
    private final OaIssueReferences references;
    private final JdbcClient jdbc;
    private final BusinessClock clock;
    private final OperationAudit audit;
    private final TransactionTemplate writes;

    OaPresalesSourceService(PresalesService service, PresalesMapper supports, PresalesRelations relations,
                            OaPresalesSourceMapper sources, OaPresalesCustomers customers, OaIssueReferences references,
                            JdbcClient jdbc, BusinessClock clock, OperationAudit audit, TransactionTemplate transaction) {
        this.service = service;
        this.supports = supports;
        this.relations = relations;
        this.sources = sources;
        this.customers = customers;
        this.references = references;
        this.jdbc = jdbc;
        this.clock = clock;
        this.audit = audit;
        writes = new TransactionTemplate(transaction.getTransactionManager());
        writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Transactional(readOnly = true)
    public OaPresalesSourceMapper.View get(CurrentUser actor, long id) {
        service.requireReadable(actor, id);
        return sources.view(id).orElse(null);
    }

    OaPresalesSourceMapper.View acknowledge(CurrentUser actor, long id, String hash) {
        return writes.execute(tx -> {
            service.requireReadable(actor, id);
            var support = supports.read(id, true).orElseThrow(PresalesRules::notFound);
            var source = sources.byId(id).orElseThrow(OaPresalesSourceService::missing);
            if (!source.hash().equals(hash)) {
                throw new ApiException(HttpStatus.CONFLICT, "OA_SOURCE_CHANGED", "来源已更新，请重新核对");
            }
            if (source.pendingConflict() || !hash.equals(source.reviewedHash())) {
                sources.acknowledge(support, relations.owners(id), source);
                audit.record(actor.id(), TargetType.PRESALES_SUPPORT.name(), id, "OA_ACKNOWLEDGE");
            }
            return view(id);
        });
    }

    OaPresalesSourceMapper.View customer(CurrentUser actor, long id, long version, String input) {
        service.requireReadable(actor, id);
        var before = supports.read(id, false).orElseThrow(PresalesRules::notFound);
        if (before.version() != version) throw PresalesRules.versionConflict();
        String original = OaPresalesCustomers.original(input);
        if (OaPresalesBatch.length(OaPresalesCustomers.key(original)) > 768) {
            throw IssueChecks.field("customerName", "客户名称不能超过 768 字符");
        }
        String number = customers.reserve(original);
        String name = OaCustomerNames.normalizeKey(original);
        boolean invalidProject = OaPresalesBatch.length(name) > 120;
        var cache = references.newCache();
        var choice = references.project(cache, name.isEmpty() || invalidProject ? null : name, invalidProject);
        var reservation = references.reserve(List.of(choice), new OaWorkflowClient.Token());
        return writes.execute(tx -> {
            var project = references.project(actor, cache, before.integrationProjectId(), choice,
                    !name.isEmpty() && !invalidProject, reservation);
            service.locked(id, version);
            sources.byId(id).orElseThrow(OaPresalesSourceService::missing);
            Long customer = customers.ensure(original, number);
            setCustomer(id, name.isEmpty() ? null : project.id(), customer);
            sources.confirmCustomer(id, project.pending());
            var after = supports.read(id, false).orElseThrow(PresalesRules::notFound);
            sources.afterManualChange(after, relations.owners(id), false, false);
            audit.record(actor.id(), TargetType.PRESALES_SUPPORT.name(), id, "OA_CUSTOMER");
            return view(id);
        });
    }

    private void setCustomer(long id, Long project, Long customer) {
        jdbc.sql("""
                UPDATE t_presales_support SET integration_project_id=:project,customer_id=:customer,
                    version=version+1,update_time=:now WHERE id=:id
                """).param("project", project).param("customer", customer).param("now", clock.utcDateTime())
                .param("id", id).update();
    }

    private OaPresalesSourceMapper.View view(long id) {
        return sources.view(id).orElseThrow(OaPresalesSourceService::missing);
    }

    private static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "OA_SOURCE_NOT_FOUND", "售前技术支持没有 OA 来源");
    }
}
