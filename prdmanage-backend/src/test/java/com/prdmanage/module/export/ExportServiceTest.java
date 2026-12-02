package com.prdmanage.module.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

class ExportServiceTest {

    private static final CurrentUser ACTOR = new CurrentUser(42, "USER42", "验收管理员", true);

    @Test
    void passesTheAuthorizedRequestFiltersAndCurrentPageWindow() {
        var filters = JsonNodeFactory.instance.objectNode().put("ownerId", "55");
        var sort = JsonNodeFactory.instance.objectNode().put("field", "updateTime");
        var request = new ExportRequest(filters, sort, ExportRequest.Scope.CURRENT_PAGE, ExportRequest.Format.CSV, 3, 10);
        var adapter = adapter((actor, supplied, offset, limit) -> {
            assertThat(actor).isEqualTo(ACTOR);
            assertThat(supplied).isSameAs(request);
            assertThat(offset).isEqualTo(20);
            assertThat(limit).isEqualTo(10);
            return new ExportAdapter.ExportRows(List.of("任务"), List.of());
        });
        assertThat(service(adapter, 50).collect(ACTOR, ExportResource.TASKS, request).columns()).containsExactly("任务");
    }

    @Test
    void boundsFilteredResultsBeforeTheResponseIsWritten() {
        var adapter = adapter((actor, request, offset, limit) -> {
            assertThat(offset).isZero();
            assertThat(limit).isEqualTo(3);
            return new ExportAdapter.ExportRows(List.of("任务"), List.of(List.of("A"), List.of("B"), List.of("C")));
        });
        var request = new ExportRequest(null, null, ExportRequest.Scope.FILTERED_ALL, ExportRequest.Format.XLSX, null, null);
        assertThatThrownBy(() -> service(adapter, 2).collect(ACTOR, ExportResource.TASKS, request))
                .isInstanceOfSatisfying(ApiException.class, error ->
                        assertThat(error.errorCode()).isEqualTo("EXPORT_LIMIT_EXCEEDED"));
    }

    private static ExportService service(ExportAdapter adapter, int maxRows) {
        var beans = new DefaultListableBeanFactory();
        beans.registerSingleton("adapter", adapter);
        return new ExportService(beans.getBeanProvider(ExportAdapter.class), null, maxRows);
    }

    private static ExportAdapter adapter(Fetch fetch) {
        return new ExportAdapter() {
            @Override
            public ExportResource resource() {
                return ExportResource.TASKS;
            }

            @Override
            public ExportRows fetch(CurrentUser actor, ExportRequest request, long offset, int limit) {
                return fetch.rows(actor, request, offset, limit);
            }
        };
    }

    private interface Fetch {
        ExportAdapter.ExportRows rows(CurrentUser actor, ExportRequest request, long offset, int limit);
    }
}
