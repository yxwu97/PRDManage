package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import java.time.LocalDate;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import static com.prdmanage.module.performance.review.ReviewAdjustmentTypes.*;

@Service
public class ReviewAdjustmentService {
    private static final Set<String> COMMON=Set.of("userId","requestId","revision","periodVersion","version",
        "operation","indicator","description");
    private final MonthlyReviewService monthly;

    public ReviewAdjustmentService(MonthlyReviewService monthly) { this.monthly=monthly; }

    record Edit(long user,long revision,String key,Long inputId,boolean fromList,JsonNode body) {
        String requestId() { return body.path("requestId").textValue(); }
        String periodVersion() { return fromList?body.path("periodVersion").textValue():null; }
        String description() { return body.path("description").textValue().strip(); }
        void authorize(ReviewAdjustmentAccess access,CurrentUser actor,LocalDate month) {
            access.requireWrite(actor,month,revision,user,key,fromList);
            if (inputId!=null) access.requireSource(actor,month,revision,user,key,inputId);
        }
    }

    private static void version(JsonNode body,String field) {
        String value=body.path(field).textValue();
        if (!"0".equals(value)) number(value,true);
    }

    private static Edit parse(JsonNode command) {
        if (command==null || !command.isObject()) throw ReviewErrors.invalid("请提交调整内容");
        String key=indicator(command.path("indicator").textValue(),true);
        String op=command.path("operation").asText();
        Set<String> fields=switch (op) {
            case "SET" -> Set.of("inputId","fixedDeduction");
            case "RESTORE" -> Set.of("inputId");
            case "ADD" -> Set.of("event","confirmReplaceZero");
            case "EDIT" -> Set.of("eventKey","event");
            case "REMOVE" -> Set.of("eventKey");
            default -> throw ReviewErrors.invalid("调整操作无效");
        };
        if (automatic(key)!=fields.contains("inputId"))
            throw ReviewErrors.invalid("该类型不允许此操作");
        command.fieldNames().forEachRemaining(name->{
            if (!COMMON.contains(name) && !fields.contains(name)) throw ReviewErrors.invalid("包含不支持的调整字段");
        });
        String reason=command.path("description").textValue();
        if (reason==null || reason.isBlank() || reason.strip().length()>500)
            throw ReviewErrors.invalid("请填写1至500字的调整说明");
        version(command,"periodVersion");
        version(command,"version");
        return new Edit(number(command.path("userId").textValue(),true),number(command.path("revision").textValue(),true),
            key,automatic(key)?number(command.path("inputId").textValue(),true):null,true,command);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public JsonNode change(CurrentUser actor,LocalDate month,JsonNode command) {
        return monthly.edit(actor,month,parse(command));
    }
}
