package com.prdmanage.module.database;

import static com.prdmanage.module.database.DatabaseTypes.*;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/system/database")
class DatabaseViewerController {
    private final DatabaseSchemaService schema;
    private final DatabaseRowQueryService rows;
    private final DatabaseStatusService status;

    DatabaseViewerController(DatabaseSchemaService schema, DatabaseRowQueryService rows, DatabaseStatusService status) {
        this.schema = schema;
        this.rows = rows;
        this.status = status;
    }

    @GetMapping("/tables")
    Result<TableListResult> listTables(@AuthenticationPrincipal CurrentUser actor,
                                      @RequestParam(required = false) String q,
                                      @RequestParam(required = false) String module) {
        requireAdmin(actor);
        return Result.ok(schema.listTables(q, module));
    }

    @GetMapping("/tables/{tableName}/schema")
    Result<TableSchemaDetail> getTableSchema(@AuthenticationPrincipal CurrentUser actor, @PathVariable String tableName) {
        requireAdmin(actor);
        return Result.ok(schema.getTableSchema(tableName));
    }

    @GetMapping("/tables/{tableName}/rows")
    Result<TableRowPage> listTableRows(@AuthenticationPrincipal CurrentUser actor, @PathVariable String tableName,
                                      @ModelAttribute RowQuery query) {
        requireAdmin(actor);
        return Result.ok(rows.listTableRows(tableName, query));
    }

    @GetMapping("/status")
    Result<DatabaseStatusSnapshot> getStatus(@AuthenticationPrincipal CurrentUser actor) {
        requireAdmin(actor);
        return Result.ok(status.getStatus());
    }

    private static void requireAdmin(CurrentUser actor) {
        if (actor == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "请先登录");
        }
        if (!actor.systemAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无操作权限");
        }
    }
}
