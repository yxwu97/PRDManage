package com.prdmanage.module.file;

import com.prdmanage.module.access.TargetType;

public enum UploadPurpose {
    RD_TASK_ATTACHMENT(TargetType.RD_TASK, "t_rd_task_attachment", "task_id", null, false),
    ISSUE_ATTACHMENT(TargetType.ISSUE, "t_issue_attachment", "issue_id", "ATTACHMENT", false),
    ISSUE_PROBLEM_IMAGE(TargetType.ISSUE, "t_issue_attachment", "issue_id", "PROBLEM_IMAGE", true),
    ISSUE_SOLUTION_IMAGE(TargetType.ISSUE, "t_issue_attachment", "issue_id", "SOLUTION_IMAGE", true),
    PRESALES_ATTACHMENT(TargetType.PRESALES_SUPPORT, "t_presales_support_attachment", "support_id", "ATTACHMENT", false),
    PRESALES_REQUIREMENT_IMAGE(TargetType.PRESALES_SUPPORT, "t_presales_support_attachment", "support_id", "REQUIREMENT_IMAGE", true),
    PRESALES_SOLUTION_IMAGE(TargetType.PRESALES_SUPPORT, "t_presales_support_attachment", "support_id", "SOLUTION_IMAGE", true),
    PRESALES_REPORT_IMAGE(TargetType.PRESALES_SUPPORT, "t_presales_support_attachment", "support_id", "REPORT_IMAGE", true),
    DEVICE_IMAGE(TargetType.DEVICE_MODEL, "t_device_image", "device_model_id", null, true),
    INTEGRATION_TASK_ATTACHMENT(TargetType.INTEGRATION_TASK, "t_integration_task_attachment", "task_id", null, false),
    COMMENT_ATTACHMENT(null, "t_comment_attachment", "comment_id", null, false),
    DOCUMENT_VERSION(null, "t_document_version", "document_id", null, false);

    private final TargetType targetType;
    private final String table;
    private final String ownerColumn;
    private final String bindingPurpose;
    private final boolean imageRequired;

    UploadPurpose(TargetType targetType, String table, String ownerColumn, String bindingPurpose,
                  boolean imageRequired) {
        this.targetType = targetType;
        this.table = table;
        this.ownerColumn = ownerColumn;
        this.bindingPurpose = bindingPurpose;
        this.imageRequired = imageRequired;
    }

    public TargetType targetType() {
        return targetType;
    }

    String table() {
        return table;
    }

    String ownerColumn() {
        return ownerColumn;
    }

    String bindingPurpose() {
        return bindingPurpose;
    }

    boolean imageRequired() {
        return imageRequired;
    }
}
