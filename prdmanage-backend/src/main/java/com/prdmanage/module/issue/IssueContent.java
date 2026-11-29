package com.prdmanage.module.issue;

import static com.prdmanage.module.file.UploadPurpose.*;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.ObjectKey;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.file.FileBindingService;
import com.prdmanage.module.file.UploadPurpose;
import com.prdmanage.module.issue.IssueHtml.Sanitized;
import com.prdmanage.module.issue.IssueTypes.AttachmentPurpose;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
class IssueContent {
    private final FileBindingService files;
    private final IssueRelations relations;

    IssueContent(FileBindingService files, IssueRelations relations) {
        this.files = files;
        this.relations = relations;
    }

    void bind(CurrentUser actor, long issueId, Sanitized problem, List<Long> declared, List<Long> ordinary,
              SolutionWrite solution) {
        var purposes = new EnumMap<UploadPurpose, List<Long>>(UploadPurpose.class);
        if (problem != null) {
            validateImages(issueId, AttachmentPurpose.PROBLEM_IMAGE, problem, declared, "problemImageFileIds");
            purposes.put(ISSUE_PROBLEM_IMAGE, problem.imageIds());
        } else if (declared != null && !declared.isEmpty()) {
            throw IssueChecks.field("problemImageFileIds", "请同时提交包含图片引用的问题正文");
        }
        if (ordinary != null) {
            purposes.put(ISSUE_ATTACHMENT, ordinary);
        }
        if (solution != null) {
            Sanitized html = solution.value();
            if (html != null) {
                validateImages(issueId, AttachmentPurpose.SOLUTION_IMAGE, html, solution.declared(), "solutionImageFileIds");
            }
            purposes.put(ISSUE_SOLUTION_IMAGE, html == null ? List.of() : html.imageIds());
        }
        if (!purposes.isEmpty()) {
            files.replace(actor, new ObjectKey(TargetType.ISSUE, issueId), purposes);
        }
    }

    void bindSolution(CurrentUser actor, long issueId, Sanitized solution, List<Long> declared) {
        bind(actor, issueId, null, null, null, new SolutionWrite(solution, declared));
    }

    private void validateImages(long issueId, AttachmentPurpose purpose, Sanitized html, List<Long> declared,
                                String field) {
        if (html.imageIds().isEmpty()) {
            return;
        }
        Set<Long> permitted = new HashSet<>(relations.attachmentIds(issueId, purpose));
        if (declared != null) {
            permitted.addAll(declared);
        }
        if (!permitted.containsAll(html.imageIds())) {
            throw IssueChecks.field(field, "请声明正文中新增的图片引用");
        }
    }

    record SolutionWrite(Sanitized value, List<Long> declared) {
        String html() {
            return value == null ? null : value.html();
        }
    }
}
