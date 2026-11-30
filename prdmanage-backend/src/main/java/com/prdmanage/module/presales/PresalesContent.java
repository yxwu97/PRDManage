package com.prdmanage.module.presales;

import static com.prdmanage.module.file.UploadPurpose.*;
import static com.prdmanage.module.presales.PresalesTypes.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.file.FileBindingService;
import com.prdmanage.module.file.UploadPurpose;
import com.prdmanage.module.issue.IssueChecks;
import com.prdmanage.module.issue.IssueHtml;
import com.prdmanage.module.issue.IssueHtml.Sanitized;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
class PresalesContent {
    private final IssueHtml html;
    private final FileBindingService files;
    private final PresalesRelations relations;

    PresalesContent(IssueHtml html, FileBindingService files, PresalesRelations relations) {
        this.html = html;
        this.files = files;
        this.relations = relations;
    }

    Edits create(Create input) {
        return new Edits(new RichWrite(html.sanitize(input.requirementHtml(), "requirementHtml"), input.requirementImageFileIds()),
                new RichWrite(html.optionalSanitize(input.solutionHtml(), "solutionHtml"), input.solutionImageFileIds()),
                new RichWrite(html.optionalSanitize(input.reportHtml(), "reportHtml"), input.reportImageFileIds()),
                input.attachmentFileIds());
    }

    Edits update(Update input) {
        return new Edits(edit(input.requirementHtml(), input.requirementImageFileIds(), "requirement", true),
                edit(input.solutionHtml(), input.solutionImageFileIds(), "solution", false),
                edit(input.reportHtml(), input.reportImageFileIds(), "report", false), input.attachmentFileIds());
    }

    Edits resolve(TransitionRequest input) {
        return new Edits(null, new RichWrite(html.sanitize(input.solutionHtml(), "solutionHtml"), input.solutionImageFileIds()),
                edit(input.reportHtml(), input.reportImageFileIds(), "report", false), null);
    }

    private RichWrite edit(JsonNode field, List<Long> fileIds, String name, boolean required) {
        if (!IssueChecks.present(field)) {
            if (fileIds != null && !fileIds.isEmpty()) throw IssueChecks.field(name + "ImageFileIds", "请同时提交正文");
            return null;
        }
        var value = IssueChecks.text(field, null, name + "Html");
        return new RichWrite(required ? html.sanitize(value, name + "Html") : html.optionalSanitize(value, name + "Html"), fileIds);
    }

    void bind(CurrentUser actor, long id, Edits edits) {
        var purposes = new EnumMap<UploadPurpose, List<Long>>(UploadPurpose.class);
        bindRich(purposes, id, PRESALES_REQUIREMENT_IMAGE, AttachmentPurpose.REQUIREMENT_IMAGE, edits.requirement(), "requirementImageFileIds");
        bindRich(purposes, id, PRESALES_SOLUTION_IMAGE, AttachmentPurpose.SOLUTION_IMAGE, edits.solution(), "solutionImageFileIds");
        bindRich(purposes, id, PRESALES_REPORT_IMAGE, AttachmentPurpose.REPORT_IMAGE, edits.report(), "reportImageFileIds");
        if (edits.attachments() != null) purposes.put(PRESALES_ATTACHMENT, edits.attachments());
        if (!purposes.isEmpty()) files.replace(actor, new ObjectKey(TargetType.PRESALES_SUPPORT, id), purposes);
    }

    private void bindRich(EnumMap<UploadPurpose, List<Long>> purposes, long id, UploadPurpose upload,
                          AttachmentPurpose attachment, RichWrite edit, String field) {
        if (edit == null) return;
        List<Long> images = edit.value() == null ? List.of() : edit.value().imageIds();
        if (images.isEmpty() && edit.declared() != null && !edit.declared().isEmpty()) {
            throw IssueChecks.field(field, "正文中没有所声明的图片引用");
        }
        if (!images.isEmpty()) {
            var allowed = new HashSet<>(relations.attachmentIds(id, attachment));
            if (edit.declared() != null) allowed.addAll(edit.declared());
            if (!allowed.containsAll(images)) throw IssueChecks.field(field, "请声明正文中新增的图片引用");
        }
        purposes.put(upload, images);
    }

    void unbindOaReplacedImages(CurrentUser actor, long id, PresalesMapper.Stored before, OaWrite after) {
        var changed = new EnumMap<UploadPurpose, List<Long>>(UploadPurpose.class);
        if (!java.util.Objects.equals(before.requirementHtml(), after.requirementHtml())) changed.put(PRESALES_REQUIREMENT_IMAGE, List.of());
        if (!java.util.Objects.equals(before.solutionHtml(), after.solutionHtml())) changed.put(PRESALES_SOLUTION_IMAGE, List.of());
        if (!java.util.Objects.equals(before.reportHtml(), after.reportHtml())) changed.put(PRESALES_REPORT_IMAGE, List.of());
        if (!changed.isEmpty()) files.replace(actor, new ObjectKey(TargetType.PRESALES_SUPPORT, id), changed);
    }

    record RichWrite(Sanitized value, List<Long> declared) {
        String html() { return value == null ? null : value.html(); }
    }

    record Edits(RichWrite requirement, RichWrite solution, RichWrite report, List<Long> attachments) {
        String requirementOr(String prior) { return requirement == null ? prior : requirement.html(); }
        String solutionOr(String prior) { return solution == null ? prior : solution.html(); }
        String reportOr(String prior) { return report == null ? prior : report.html(); }
    }
}
