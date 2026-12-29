package com.prdmanage.module.performance.review;

import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewFeedbackMapper {
    private final JdbcClient db;

    public ReviewFeedbackMapper(JdbcClient db) { this.db = db; }

    public record Locked(long version, String state, String selfConfirmation, String approval) {}

    public Locked lock(long sheet) {
        return db.sql("SELECT version,state,self_confirmation,approval FROM t_review_sheet WHERE id=? FOR UPDATE")
                .param(sheet).query(Locked.class).single();
    }

    public void update(long sheet,Map<String,String> values) {
        db.sql("""
            UPDATE t_review_sheet SET
                rating=IF(:changeRating,:rating,rating),
                feedback=IF(:changeFeedback,:feedback,feedback),
                self_confirmation=IF(:changeSelf,:selfConfirmation,self_confirmation),
                approval=IF(:changeApproval,:approval,approval),
                version=version+1
            WHERE id=:sheet
            """)
            .param("changeRating",values.containsKey("rating")).param("rating",values.get("rating"))
            .param("changeFeedback",values.containsKey("feedback")).param("feedback",values.get("feedback"))
            .param("changeSelf",values.containsKey("self_confirmation")).param("selfConfirmation",values.get("self_confirmation"))
            .param("changeApproval",values.containsKey("approval")).param("approval",values.get("approval"))
            .param("sheet",sheet).update();
    }
}
