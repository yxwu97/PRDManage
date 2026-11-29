package com.prdmanage.module.commentcenter;

import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.PageResult;
import com.prdmanage.module.access.CollaborationPage;
import com.prdmanage.module.access.CollaborationTargets;
import com.prdmanage.module.access.TargetType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CommentCenterService {

    private final CollaborationTargets targets;
    private final JdbcClient jdbc;

    CommentCenterService(CollaborationTargets targets, JdbcClient jdbc) {
        this.targets = targets;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public PageResult<Target> targets(CurrentUser actor, String q, String objectType, TargetType targetType,
                                      Long targetId, CollaborationPage page) {
        var selection = targets.select(actor, objectType, targetType, targetId, q);
        int count = jdbc.sql(selection.cte() + "SELECT COUNT(*) FROM visible_targets").params(selection.parameters())
                .query(Integer.class).single();
        var rows = jdbc.sql(selection.cte() + """
                SELECT target_type,target_id,object_type,name,number,read_only,detail_path
                FROM visible_targets ORDER BY update_time DESC,target_type,target_id DESC LIMIT :limit OFFSET :offset
                """).params(selection.parameters()).param("limit", page.size()).param("offset", page.offset())
                .query(Target.class).list();
        return new PageResult<>(rows, count, page.number(), page.size());
    }

    record Target(TargetType targetType, long targetId, String objectType, String name, String number,
                  boolean readOnly, String detailPath) {
    }
}
