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
    enum Mode { DEFAULT, INCREMENTAL, FULL }

    record Settings(boolean enabled, String endpointUrl, String startDate, int timeoutSeconds, long version,
                    String workflowType, Mode mode) implements OaWorkflowClient.Settings {}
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

    Settings get(PresalesTypes.Workflow flow) {
        return get(flow, false);
    }

    private Settings get(PresalesTypes.Workflow flow, boolean lock) {
        return jdbc.sql("""
                SELECT enabled,endpoint_url,start_date,timeout_seconds,version
                FROM t_presales_oa_sync_config WHERE workflow_type=?
                """ + (lock ? " FOR UPDATE" : "")).param(flow.name()).query((rs, n) -> new Settings(rs.getBoolean("enabled"), rs.getString("endpoint_url"),
                        rs.getString("start_date"), rs.getInt("timeout_seconds"), rs.getLong("version"), flow.name(), Mode.DEFAULT)).single();
    }

    Settings validatedForRun(PresalesTypes.Workflow flow, Mode mode, String overrideStartDate) {
        var stored = get(flow, true);
        if (!stored.enabled()) throw invalid("请先在系统管理启用 OA 同步");
        validate(stored);
        String date = switch (mode) {
            case DEFAULT -> stored.startDate();
            case INCREMENTAL -> overrideStartDate;
            case FULL -> null;
        };
        return new Settings(true, stored.endpointUrl(), date, stored.timeoutSeconds(), stored.version(), flow.name(), mode);
    }

    @Transactional
    public Settings save(CurrentUser actor, Write input, PresalesTypes.Workflow flow) {
        if (input == null || input.enabled() == null || input.timeoutSeconds() == null
                || input.version() == null || input.version() < 0) {
            throw invalid("请提交启用状态、超时和当前配置版本");
        }
        var candidate = new Settings(input.enabled(), input.endpointUrl(), input.startDate(),
                input.timeoutSeconds(), input.version(), flow.name(), Mode.DEFAULT);
        validate(candidate);
        int count = jdbc.sql("""
                UPDATE t_presales_oa_sync_config SET enabled=?,endpoint_url=?,start_date=?,timeout_seconds=?,
                    version=version+1 WHERE workflow_type=? AND version=?
                """).params(candidate.enabled(), candidate.endpointUrl(), LocalDate.parse(candidate.startDate()),
                        candidate.timeoutSeconds(), flow.name(), candidate.version()).update();
        if (count == 0) throw PresalesRules.versionConflict();
        long id = jdbc.sql("SELECT id FROM t_presales_oa_sync_config WHERE workflow_type=?")
                .param(flow.name()).query(Long.class).single();
        audit.record(actor.id(), "PRESALES_OA_SYNC_CONFIG", id, "UPDATE");
        return get(flow);
    }

    void validate(Settings settings) {
        OaSyncSettingsService.validateConnection(allowedUrls, settings.endpointUrl(), settings.startDate(),
                settings.timeoutSeconds());
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_OA_SETTINGS", message);
    }
}
