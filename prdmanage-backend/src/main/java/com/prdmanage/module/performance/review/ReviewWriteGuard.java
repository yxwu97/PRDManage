package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.*;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.module.system.OperationAudit;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ReviewWriteGuard {
    private final ReviewRequestMapper requests;
    private final ObjectMapper json;
    private final OperationAudit audit;

    public ReviewWriteGuard(ReviewRequestMapper requests, ObjectMapper mapper, OperationAudit audit) {
        this.requests = requests;
        this.json = mapper.copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
        this.audit = audit;
    }

    // Callers recheck identity and scope before entering. Return only stable non-sensitive references.
    @Transactional(propagation=Propagation.MANDATORY)
    public JsonNode once(CurrentUser actor, String action, String target, String requestId, Object input,
                         Supplier<Object> operation) {
        if (requestId==null || !requestId.matches("[A-Za-z0-9_.:-]{1,96}"))
            throw ReviewErrors.invalid("请求编号无效");
        String digest;
        try {
            digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(json.writeValueAsBytes(json.convertValue(input,Object.class))));
        } catch (Exception e) { throw ReviewErrors.invalid("请求格式错误"); }
        var row = requests.lock(actor.id(),action,target,requestId,digest);
        if (!digest.equals(row.get("payload_digest"))) throw ReviewErrors.conflict("请求编号已被其他内容使用");
        if ("SUCCEEDED".equals(row.get("state"))) {
            try { return json.readTree(row.get("result_ref").toString()); }
            catch (Exception ex) { throw new IllegalStateException("无法读取操作结果"); }
        }
        JsonNode ref = json.valueToTree(operation.get());
        long id = ((Number)row.get("id")).longValue();
        requests.succeed(id,ref.toString());
        audit.record(actor.id(),"REVIEW_REQUEST",id,action);
        return ref;
    }
}
