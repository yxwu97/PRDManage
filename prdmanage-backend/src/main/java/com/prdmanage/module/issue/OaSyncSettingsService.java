package com.prdmanage.module.issue;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.system.OperationAudit;
import com.prdmanage.module.system.permission.PermissionService;
import java.net.URI;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OaSyncSettingsService {
    static final String WORKFLOW_TYPE = "BSCM04";
    private static final String WORKFLOW_PATH = "/TuShu/getWorkflowInfo";

    record Settings(boolean enabled, String endpointUrl, String startDate, int timeoutSeconds,
                    Long priorityItemId, long version, String workflowType) implements OaWorkflowClient.Settings {}
    record Write(Boolean enabled, String endpointUrl, String startDate, Integer timeoutSeconds,
                 Long priorityItemId, Long version) {}

    private final PermissionService permissions;
    private final JdbcClient jdbc;
    private final OperationAudit audit;
    private final List<URI> allowedUrls;

    OaSyncSettingsService(JdbcClient jdbc, OperationAudit audit, PermissionService permissions,
                          @Value("${prdmanage.oa-sync.allowed-urls}") String allowedUrls) {
        this.permissions = permissions;
        this.jdbc = jdbc;
        this.audit = audit;
        this.allowedUrls = parseAllowedUrls(allowedUrls);
    }

    void requireManager(CurrentUser actor) {
        if (actor == null || !actor.systemAdmin() || !permissions.hasAction(actor, "ISSUE", "VIEW")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无运维同步权限");
        }
    }

    Settings get() {
        return jdbc.sql("""
                SELECT enabled, endpoint_url, start_date, timeout_seconds, priority_item_id, version
                FROM t_oa_sync_config WHERE id = 1
                """).query((rs, n) -> new Settings(rs.getBoolean("enabled"), rs.getString("endpoint_url"),
                        rs.getString("start_date"), rs.getInt("timeout_seconds"),
                        rs.getObject("priority_item_id", Long.class), rs.getLong("version"), WORKFLOW_TYPE)).single();
    }

    Settings validatedForRun(String overrideStartDate) {
        Settings settings = get();
        if (!settings.enabled()) throw invalid("请先在系统管理启用 OA 同步");
        Settings snapshot = overrideStartDate == null ? settings : new Settings(settings.enabled(),
                settings.endpointUrl(), overrideStartDate, settings.timeoutSeconds(), settings.priorityItemId(),
                settings.version(), settings.workflowType());
        validate(snapshot);
        return snapshot;
    }

    public static void validateOverrideStartDate(String startDate) {
        if (startDate == null) return;
        String error = startDateError(startDate);
        if (error != null) throw IssueChecks.field("startDate", error);
    }

    @Transactional
    public Settings save(CurrentUser actor, Write input) {
        if (input == null || input.enabled() == null || input.timeoutSeconds() == null
                || input.version() == null || input.version() < 0) {
            throw invalid("请提交启用状态、超时和当前配置版本");
        }
        Settings settings = new Settings(input.enabled(), input.endpointUrl(), input.startDate(),
                input.timeoutSeconds(), input.priorityItemId(), input.version(), WORKFLOW_TYPE);
        validate(settings);
        int count = jdbc.sql("""
                UPDATE t_oa_sync_config SET enabled = ?, endpoint_url = ?, start_date = ?,
                       timeout_seconds = ?, priority_item_id = ?, version = version + 1
                WHERE id = 1 AND version = ?
                """).params(settings.enabled(), settings.endpointUrl(), LocalDate.parse(settings.startDate()),
                        settings.timeoutSeconds(), settings.priorityItemId(), settings.version()).update();
        if (count == 0) throw new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "OA 同步配置已更新，请重新读取");
        audit.record(actor.id(), "OA_SYNC_CONFIG", 1, "UPDATE");
        return get();
    }

    void validate(Settings settings) {
        validateConnection(allowedUrls, settings.endpointUrl(), settings.startDate(), settings.timeoutSeconds());
        if (settings.priorityItemId() == null || !jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM t_dictionary_item i JOIN t_dictionary d ON d.id = i.dictionary_id
                  WHERE i.id = ? AND d.dict_code = 'ISSUE_PRIORITY' AND d.status = 'ACTIVE' AND i.status = 'ACTIVE')
                """).param(settings.priorityItemId()).query(Boolean.class).single()) {
            throw invalid("请选择启用的工单优先级");
        }
    }

    public static List<URI> parseAllowedUrls(String allowedUrls) {
        return Arrays.stream(allowedUrls.split(",")).map(String::strip)
                .filter(url -> !url.isEmpty()).map(OaSyncSettingsService::endpoint).toList();
    }

    public static void validateConnection(List<URI> allowedUrls, String endpointUrl, String startDate, int timeout) {
        URI url = endpoint(endpointUrl);
        if (allowedUrls.stream().noneMatch(allowed -> sameEndpoint(allowed, url))) {
            throw invalid("OA 地址未列入部署批准的接口地址");
        }
        String dateError = startDateError(startDate);
        if (dateError != null) throw invalid(dateError);
        if (timeout < 5 || timeout > 600) throw invalid("请求超时须为 5 至 600 秒");
    }

    private static String startDateError(String startDate) {
        if (startDate == null || !startDate.matches("[1-9][0-9]{3}-[0-9]{2}-[0-9]{2}")) {
            return "查询起始日期须为有效的 YYYY-MM-DD 日期";
        }
        try {
            LocalDate.parse(startDate);
            return null;
        } catch (DateTimeException ex) {
            return "查询起始日期无效";
        }
    }

    private static URI endpoint(String text) {
        if (text == null || text.isBlank() || text.length() > 2048) throw invalid("请填写有效的 OA 接口地址");
        URI uri;
        try {
            uri = URI.create(text);
        } catch (IllegalArgumentException ex) {
            throw invalid("OA 接口地址格式无效");
        }
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null || !WORKFLOW_PATH.equals(uri.getRawPath())
                || uri.getPort() > 65535 || uri.getPort() == 0) {
            throw invalid("OA 地址须使用批准的协议、主机、端口与流程接口路径，且不可含账号、查询串或片段");
        }
        return uri;
    }

    private static boolean sameEndpoint(URI allowed, URI url) {
        return allowed.getScheme().equalsIgnoreCase(url.getScheme()) && allowed.getHost().equalsIgnoreCase(url.getHost())
                && effectivePort(allowed) == effectivePort(url);
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() != -1) return uri.getPort();
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_OA_SETTINGS", message);
    }
}
