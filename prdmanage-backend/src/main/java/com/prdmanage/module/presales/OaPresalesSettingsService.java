package com.prdmanage.module.presales;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.issue.OaSyncSettingsService;
import com.prdmanage.module.issue.OaWorkflowClient;
import com.prdmanage.module.system.OperationAudit;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class OaPresalesSettingsService {
    private static final String FLOW = "SER01";

    record Settings(boolean enabled, String endpointUrl, String startDate, int timeoutSeconds, long version,
                    String workflowType) implements OaWorkflowClient.Settings {}
    record Write(Boolean enabled, String endpointUrl, String startDate, Integer timeoutSeconds, Long version) {}

    private final JdbcClient jdbc;
    private final OperationAudit audit;
    private final List<URI> allowedUrls;

    OaPresalesSettingsService(JdbcClient jdbc, OperationAudit audit,
                              @Value("${prdmanage.oa-sync.allowed-urls}") String allowedUrls) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.allowedUrls = OaSyncSettingsService.parseAllowedUrls(allowedUrls);
    }

    Settings get() {
        return jdbc.sql("""
                SELECT enabled,endpoint_url,start_date,timeout_seconds,version
                FROM t_presales_oa_sync_config WHERE id=1
                """).query((rs, n) -> new Settings(rs.getBoolean("enabled"), rs.getString("endpoint_url"),
                        rs.getString("start_date"), rs.getInt("timeout_seconds"), rs.getLong("version"), FLOW)).single();
    }

    Settings validatedForRun(String overrideStartDate) {
        var stored = get();
        if (!stored.enabled()) throw invalid("请先在系统管理启用 OA 同步");
        var snapshot = overrideStartDate == null ? stored : new Settings(true, stored.endpointUrl(),
                overrideStartDate, stored.timeoutSeconds(), stored.version(), FLOW);
        validate(snapshot);
        return snapshot;
    }

    @Transactional
    public Settings save(CurrentUser actor, Write input) {
        if (input == null || input.enabled() == null || input.timeoutSeconds() == null
                || input.version() == null || input.version() < 0) {
            throw invalid("请提交启用状态、超时和当前配置版本");
        }
        var candidate = new Settings(input.enabled(), input.endpointUrl(), input.startDate(),
                input.timeoutSeconds(), input.version(), FLOW);
        validate(candidate);
        int count = jdbc.sql("""
                UPDATE t_presales_oa_sync_config SET enabled=?,endpoint_url=?,start_date=?,timeout_seconds=?,
                    version=version+1 WHERE id=1 AND version=?
                """).params(candidate.enabled(), candidate.endpointUrl(), LocalDate.parse(candidate.startDate()),
                        candidate.timeoutSeconds(), candidate.version()).update();
        if (count == 0) throw PresalesRules.versionConflict();
        audit.record(actor.id(), "PRESALES_OA_SYNC_CONFIG", 1, "UPDATE");
        return get();
    }

    private void validate(Settings settings) {
        OaSyncSettingsService.validateConnection(allowedUrls, settings.endpointUrl(), settings.startDate(),
                settings.timeoutSeconds());
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_OA_SETTINGS", message);
    }
}
