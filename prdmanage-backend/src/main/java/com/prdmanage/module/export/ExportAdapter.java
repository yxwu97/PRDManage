package com.prdmanage.module.export;

import com.prdmanage.common.CurrentUser;
import java.util.List;

public interface ExportAdapter {

    ExportResource resource();

    /**
     * Apply the same authorized filter and sort as the list, and enforce the supplied offset and limit in SQL.
     * The TASKS adapter always intersects the caller's participation regardless of submitted filters.
     */
    ExportRows fetch(CurrentUser actor, ExportRequest request, long offset, int limit);

    record ExportRows(List<String> columns, List<List<?>> rows) {
    }
}
