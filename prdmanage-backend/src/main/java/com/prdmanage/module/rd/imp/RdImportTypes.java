package com.prdmanage.module.rd.imp;

import com.prdmanage.common.ApiException;
import com.prdmanage.module.rd.RdTypes.TaskStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;

final class RdImportTypes {
    private RdImportTypes() {}

    enum Status {
        QUEUED, RUNNING, SUCCEEDED, PARTIAL_FAILED, FAILED;
        boolean terminal() {
            return this != QUEUED && this != RUNNING;
        }
    }

    enum Kind { SHEET, PACKAGE, TASK }

    record RdImportRun(long runId, Status status, String fileName, int sheetCount, int processedSheets,
                       String currentSheetName, int totalRows, int processedRows, int succeededCount, int failedCount,
                       int createdProjectCount, int createdPackageCount, int createdTaskCount, int updatedTaskCount,
                       int importedDocumentCount, String batchError, boolean failureExportable,
                       LocalDateTime startedAt, LocalDateTime finishedAt) {}

    record SheetName(String project, String manager, String internalNo) {}
    record SheetSpec(String name, SheetName info, List<RowSpec> rows, String errorCode, String reason) {}

    record RowSpec(int number, Kind kind, String work, String parent, String status, String owners,
                   String assistants, String reviewers, String remarks, DateValue planned, DateValue actual,
                   List<Attachment> attachments, Map<String, String> raw) {}

    record DateValue(LocalDate date, String invalid) {
        LocalDate require(String column) {
            if (invalid != null) throw RdImportTypes.invalid("INVALID_DATE", column + "不是有效日期：" + invalid);
            return date;
        }
    }

    record Attachment(String name, String link, EmbeddedMedia embedded) {}
    record EmbeddedMedia(java.nio.file.Path path, String extension) {}

    record Failure(long id, String sheetName, Integer rowNumber, Kind recordKind, String workContent,
                   String parentName, String errorCode, String reason) {}

    record ProjectSelection(long id, boolean created) {}
    record Applied(int packages, int created, int updated, int documents) {}

    static TaskStatus taskStatus(String value) {
        return switch (value) {
            case "", "待开始" -> TaskStatus.NOT_STARTED;
            case "进行中", "已延迟" -> TaskStatus.IN_PROGRESS;
            case "已搁置" -> TaskStatus.ON_HOLD;
            case "已完成" -> TaskStatus.COMPLETED;
            case "已取消" -> TaskStatus.CANCELLED;
            default -> throw invalid("INVALID_TASK_STATUS", "未知事项状态：" + value);
        };
    }

    static List<String> people(String input) {
        return java.util.Arrays.stream(input.split("[，,、]")).map(String::strip).filter(s -> !s.isEmpty())
                .distinct().toList();
    }

    static ApiException invalid(String code, String reason) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, reason);
    }
}
