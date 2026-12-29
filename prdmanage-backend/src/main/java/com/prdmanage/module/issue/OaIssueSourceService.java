package com.prdmanage.module.issue;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.OaSourcePolicy;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class OaIssueSourceService {
    private final IssueService issues;
    private final IssueMapper mapper;
    private final OaIssueSourceMapper sources;

    OaIssueSourceService(IssueService issues, IssueMapper mapper, OaIssueSourceMapper sources) {
        this.issues = issues;
        this.mapper = mapper;
        this.sources = sources;
    }

    @Transactional(readOnly = true)
    public OaIssueSourceMapper.View get(CurrentUser actor, long id) {
        issues.requireReadable(actor, id);
        return sources.view(id).orElse(null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OaIssueSourceMapper.View acknowledge(CurrentUser actor, long id, String hash) {
        throw rejectSourceWrite(actor, id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OaIssueSourceMapper.View customer(CurrentUser actor, long id, long version, String original) {
        throw rejectSourceWrite(actor, id);
    }

    private ApiException rejectSourceWrite(CurrentUser actor, long id) {
        issues.requireReadable(actor, id);
        var issue = mapper.read(id, true).orElseThrow(IssueChecks::notFound);
        issues.requireReadable(actor, id);
        if (!issue.hasOaSource()) return new ApiException(HttpStatus.NOT_FOUND, "OA_SOURCE_NOT_FOUND", "工单没有 OA 来源");
        return OaSourcePolicy.readOnly();
    }
}
