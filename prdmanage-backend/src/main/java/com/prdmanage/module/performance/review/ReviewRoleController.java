package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.*;
import com.prdmanage.module.performance.review.ReviewRoleMapper.EditContext;
import com.prdmanage.module.performance.review.ReviewRoleService.Assignment;
import com.prdmanage.module.performance.review.ReviewRoleService.Change;
import java.util.ArrayList;
import java.util.Set;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/performance/review-roles")
public class ReviewRoleController {
    private final ReviewRoleService service;
    public ReviewRoleController(ReviewRoleService service) { this.service=service; }

    @GetMapping
    Result<?> catalog(@AuthenticationPrincipal CurrentUser actor) { return Result.ok(service.catalog(actor)); }

    @GetMapping("/members")
    Result<?> members(@AuthenticationPrincipal CurrentUser actor,@RequestParam(required=false) String month,
            @RequestParam(required=false) String roleCode,@RequestParam(required=false) String q,
            @RequestParam(required=false) String userId,@RequestParam(defaultValue="1") String pageNum,
            @RequestParam(defaultValue="20") String pageSize) {
        return Result.ok(service.members(actor,month,roleCode,q,person(userId),page(pageNum),page(pageSize)));
    }

    @GetMapping("/changes")
    Result<?> changes(@AuthenticationPrincipal CurrentUser actor,@RequestParam(required=false) String userId,
            @RequestParam(required=false) String month,@RequestParam(defaultValue="1") String pageNum,
            @RequestParam(defaultValue="20") String pageSize) {
        return Result.ok(service.changes(actor,person(userId),month,page(pageNum),page(pageSize)));
    }

    private static Long person(String id) {
        if (id==null) return null;
        try { return Long.valueOf(id); }
        catch (NumberFormatException ex) { throw ReviewErrors.invalid("人员编号无效"); }
    }

    private static int page(String value) {
        try { return Integer.parseInt(value); }
        catch (NumberFormatException ex) { throw ReviewErrors.invalid("分页参数无效"); }
    }

    @com.prdmanage.module.access.UpdateAction
    @PostMapping("/members")
    Result<?> save(@AuthenticationPrincipal CurrentUser actor,@RequestBody JsonNode body) {
        // Treat only an explicit JSON null as a cancellation. Reject unrecognised write fields.
        fields(body,Set.of("requestId","changes","editContext"));
        var entries=body.path("changes");
        if (!entries.isArray() || entries.isEmpty() || entries.size()>100)
            throw ReviewErrors.invalid("请选择 1 至 100 人");
        var changes=new ArrayList<Change>();
        for (var entry:entries) {
            fields(entry,Set.of("userId","roleCode","version"));
            changes.add(new Change(text(entry,"userId",false),text(entry,"roleCode",true),text(entry,"version",false)));
        }
        EditContext edit=null;
        if (body.has("editContext")) {
            var context=body.get("editContext");
            fields(context,Set.of("mode","effectiveMonth","cutoverVersion"));
            if (context.size()!=3) throw ReviewErrors.conflict("缺少编辑依据，请刷新后重新选择");
            edit=new EditContext(text(context,"mode",false),text(context,"effectiveMonth",true),
                    text(context,"cutoverVersion",false));
        }
        return Result.ok(service.assign(actor,new Assignment(text(body,"requestId",false),changes,edit)));
    }

    private static void fields(JsonNode object,Set<String> allowed) {
        if (!object.isObject()) throw ReviewErrors.invalid("绩效角色参数格式错误");
        var names=object.fieldNames();
        while(names.hasNext()) if (!allowed.contains(names.next())) throw ReviewErrors.invalid("包含不支持的编辑字段");
    }

    private static String text(JsonNode object,String key,boolean nullable) {
        var value=object.path(key);
        if (nullable && value.isNull()) return null;
        if (!value.isTextual()) throw ReviewErrors.invalid("请核对字段 "+key);
        return value.textValue();
    }
}
