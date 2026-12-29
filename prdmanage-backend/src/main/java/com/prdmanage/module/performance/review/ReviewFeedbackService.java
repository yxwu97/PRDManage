package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.CurrentUser;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReviewFeedbackService {
    private static final Map<String,String> COLUMNS=Map.of("rating","rating","feedback","feedback",
        "selfConfirmation","self_confirmation","approval","approval");
    private final ReviewAccessPolicy access;
    private final ReviewWriteGuard guard;
    private final ReviewPeriodService periods;
    private final ReviewSheetMapper sheets;
    private final ReviewFeedbackMapper mapper;
    private final ReviewTypes dates;

    public ReviewFeedbackService(ReviewAccessPolicy access,ReviewWriteGuard guard,ReviewPeriodService periods,
                                 ReviewSheetMapper sheets,ReviewFeedbackMapper mapper,ReviewTypes dates) {
        this.dates=dates;
        this.access=access; this.guard=guard; this.periods=periods; this.sheets=sheets; this.mapper=mapper;
    }

    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public JsonNode save(CurrentUser actor,LocalDate m,long id,JsonNode data) {
        access.person(actor,id);
        var values=new TreeMap<String,String>();
        data.fieldNames().forEachRemaining(key->{
            if (Set.of("requestId","revision","version").contains(key)) return;
            String column=COLUMNS.get(key);
            if (column==null) throw ReviewErrors.invalid("不支持的反馈字段");
            if ("selfConfirmation".equals(key) && actor.id()!=id) throw ReviewErrors.denied();
            access.require(actor,column.toUpperCase(Locale.ROOT));
            var node=data.get(key);
            if (!node.isTextual() && !node.isNull()) throw ReviewErrors.invalid("请填写文本");
            String value=node.asText("").strip();
            if (value.length()>("rating".equals(key)?120:4000)) throw ReviewErrors.invalid("填写内容过长");
            values.put(column,value.isEmpty()?null:value);
        });
        if (values.isEmpty()) throw ReviewErrors.invalid("未提交反馈字段");
        if (!m.isBefore(dates.current())) throw ReviewErrors.monthOpen();
        return guard.once(actor,"FEEDBACK",m+"/"+id,data.path("requestId").textValue(),data,()->{
            var period=periods.writable(m,data.path("revision").asText());
            periods.requireAligned(m);
            long sheet=sheets.sheet(m,period.revision(),id);
            var row=mapper.lock(sheet);
            long version=row.version();
            if (!Long.toString(version).equals(data.path("version").asText()))
                throw ReviewErrors.conflict("月表已更新");
            if (row.approval()!=null || row.selfConfirmation()!=null && !values.keySet().equals(Set.of("approval")))
                throw ReviewErrors.conflict("已确认或批准的月表不能覆盖");
            if (!"READY".equals(row.state()) && (values.containsKey("approval") || values.containsKey("self_confirmation")))
                throw ReviewErrors.conflict("待核月表不得签字或批准");
            if (!m.isBefore(dates.current())) throw ReviewErrors.monthOpen();
            mapper.update(sheet,values);
            return Map.of("revision",Long.toString(period.revision()),"version",Long.toString(version+1),
                "state",row.state(),"fields",values.keySet());
        });
    }
}
