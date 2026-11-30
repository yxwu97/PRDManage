package com.prdmanage.module.issue;

import static com.prdmanage.module.access.TargetType.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectAccessService;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.issue.IssueMapper.Stored;
import com.prdmanage.module.issue.IssueTypes.Create;
import com.prdmanage.module.issue.IssueTypes.Update;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class IssueObjectLinks {
    private final ObjectAccessService access;
    private final JdbcClient jdbc;

    IssueObjectLinks(ObjectAccessService access, JdbcClient jdbc) {
        this.access = access;
        this.jdbc = jdbc;
    }

    public void lockIntegrationProject(CurrentUser actor, Long previous, Long desired) {
        if (Objects.equals(previous, desired)) return;
        if (previous != null && (desired == null || previous < desired)) lockExistingProject(previous);
        lockNewTarget(actor, INTEGRATION_PROJECT, previous, desired);
        if (previous != null && desired != null && previous > desired) lockExistingProject(previous);
    }

    public void lockCatalog(CurrentUser actor, Links previous, Links desired) {
        lockNewTarget(actor, HARDWARE_PRODUCT, previous.productId(), desired.productId());
        lockNewTarget(actor, DEVICE_MODEL, previous.deviceModelId(), desired.deviceModelId());
        lockNewTarget(actor, SOFTWARE_PRODUCT, previous.softwareProductId(), desired.softwareProductId());
    }

    private void lockExistingProject(long id) {
        jdbc.sql("SELECT id FROM t_integration_project WHERE id=:id FOR SHARE")
                .param("id", id).query(Long.class).optional();
    }

    private void lockNewTarget(CurrentUser actor, TargetType type, Long previous, Long desired) {
        if (desired != null && !Objects.equals(previous, desired)) {
            access.lockWritable(actor, new ObjectKey(type, desired));
        }
    }

    static String visibleJoins(ObjectAccessService access, CurrentUser actor, Map<String, Object> parameters) {
        return visibleJoins(access, actor, parameters, "i");
    }

    public static String visibleJoins(ObjectAccessService access, CurrentUser actor,
                                      Map<String, Object> parameters, String tableAlias) {
        return join(access, actor, parameters, RD_PROJECT, "t_rd_project", "project", "rd_project_id", tableAlias)
                + join(access, actor, parameters, INTEGRATION_PROJECT, "t_integration_project",
                        "integration", "integration_project_id", tableAlias)
                + join(access, actor, parameters, HARDWARE_PRODUCT, "t_product", "product", "product_id", tableAlias)
                + join(access, actor, parameters, DEVICE_MODEL, "t_device_model", "model", "device_model_id", tableAlias)
                + join(access, actor, parameters, SOFTWARE_PRODUCT, "t_software_product", "software", "software_product_id", tableAlias);
    }

    private static String join(ObjectAccessService access, CurrentUser actor, Map<String, Object> parameters,
                               TargetType type, String table, String alias, String column, String tableAlias) {
        var scope = access.scope(actor, type, alias);
        String predicate = scope.predicate();
        for (var entry : scope.parameters().entrySet()) {
            String key = "link_" + alias + "_" + entry.getKey();
            predicate = predicate.replaceAll(":" + Pattern.quote(entry.getKey()) + "\\b", ":" + key);
            parameters.put(key, entry.getValue());
        }
        return " LEFT JOIN " + table + " " + alias + " ON " + alias + ".id=" + tableAlias + "." + column
                + " AND (" + predicate + ")";
    }

    public record Links(Long integrationProjectId, Long productId, Long deviceModelId, Long softwareProductId) {
        public static final Links EMPTY = new Links(null, null, null, null);

        static Links from(Create input) {
            return new Links(input.integrationProjectId(), input.productId(), input.deviceModelId(),
                    input.softwareProductId());
        }

        static Links from(Stored row) {
            return new Links(row.integrationProjectId(), row.productId(), row.deviceModelId(),
                    row.softwareProductId());
        }

        Links edit(Update input) {
            return new Links(IssueChecks.optionalId(input.integrationProjectId(), integrationProjectId, "integrationProjectId"),
                    IssueChecks.optionalId(input.productId(), productId, "productId"),
                    IssueChecks.optionalId(input.deviceModelId(), deviceModelId, "deviceModelId"),
                    IssueChecks.optionalId(input.softwareProductId(), softwareProductId, "softwareProductId"));
        }
    }
}
