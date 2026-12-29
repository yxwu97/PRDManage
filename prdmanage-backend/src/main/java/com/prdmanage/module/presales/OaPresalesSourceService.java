package com.prdmanage.module.presales;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.access.OaSourcePolicy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class OaPresalesSourceService {
    private final PresalesService service;
    private final OaPresalesSourceMapper sources;

    OaPresalesSourceService(PresalesService service, OaPresalesSourceMapper sources) {
        this.service = service;
        this.sources = sources;
    }

    @Transactional(readOnly = true)
    public OaPresalesSourceMapper.View get(CurrentUser actor, long id) {
        service.requireReadable(actor, id);
        return sources.view(id).orElse(null);
    }

    // Both legacy endpoints are read-only. Never reserve a project, create a customer or acknowledge a hash.
    @Transactional(readOnly = true)
    public OaPresalesSourceMapper.View rejectWrite(CurrentUser actor, long id) {
        service.requireReadable(actor, id);
        if (sources.hasSource(id)) throw OaSourcePolicy.readOnly();
        throw new ApiException(HttpStatus.NOT_FOUND, "OA_SOURCE_NOT_FOUND", "技术支持没有 OA 来源");
    }
}
