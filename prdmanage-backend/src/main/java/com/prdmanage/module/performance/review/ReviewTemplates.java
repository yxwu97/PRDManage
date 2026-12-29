package com.prdmanage.module.performance.review;

import java.util.*;

public final class ReviewTemplates {
    private ReviewTemplates() {}
    public static final Map<String,String> NAMES = Map.of(
        "SUPPORT_MEMBER","技术支持组","SUPPORT_LEAD","技术支持组长","RD_MEMBER","研发组","RD_LEAD","研发组长");

    public static Set<Long> members(long id, Map<Long,String> roles) {
        Set<Long> ids = new HashSet<>(Set.of(id));
        String role = roles.get(id);
        if (role != null && role.endsWith("_LEAD")) {
            String staff = role.replace("_LEAD","_MEMBER");
            roles.forEach((user, code) -> { if (staff.equals(code)) ids.add(user); });
        }
        return ids;
    }

    public static List<ReviewTemplateRow> lines(String role) {
        return lines(role,false);
    }

    static List<ReviewTemplateRow> lines(String role, boolean expectedDates) {
        return lines(role,expectedDates,false);
    }

    static List<ReviewTemplateRow> lines(String role, boolean expectedDates, boolean revised) {
        if (role == null) return List.of();
        if (!NAMES.containsKey(role)) throw ReviewErrors.invalid("未知绩效角色");
        boolean lead = role.endsWith("_LEAD");
        int support = role.startsWith("RD") ? 20 : 50;
        var rows = new ArrayList<ReviewTemplateRow>();
        if (revised) {
            String scope = lead ? "本人及同类组员个人分平均" : "个人";
            add(rows,"SUPPORT","技术支持","按计划推进 100%",support,scope+"（五类 OA 单）",
                    taskRule(support,lead),"研发中心");
            add(rows,"RD","产品研发","按计划推进 100%",70-support,scope+"（研发任务）",
                    taskRule(70-support,lead),"研发中心");
        } else {
            String scope = lead ? "整组去重" : "个人";
            add(rows,"SUPPORT","技术支持","按计划推进 100%",support,scope+"五类 OA 单",expectedDates
                    ? "逾期每天每单扣 0.5，超过 30 单每满 5 单加 1，最多加 5。售前、售后缺预计日仍计单量和完成率，不计延期。至少一单可判延期且实扣合计为零时再加 5 分。"
                    : "逾期每天每单扣 0.5，超过 30 单每满 5 单加 1，最多加 5。有有效单且每单实扣均为零时再加 5 分（含全部免扣），恢复正扣分后撤销该奖励","研发中心");
            add(rows,"RD","产品研发","按计划推进 100%",70-support,scope+"研发任务","每项每逾期一天扣 0.5","研发中心");
        }
        add(rows,"STANDARD","研发规范达成","不符合少于 3 次",lead?10:15,"违规次数",
                revised?"首次违规起每次扣 3 分，最低 0 分":"每次扣 3","研发中心");
        add(rows,"TRAINING","培训","完成培训计划",5,"培训完成情况","超额每次加 2，未完成每次扣 5","软件开发部、综合部");
        if (lead) add(rows,"MANAGEMENT","人员管理","按制度执行",5,"未执行次数","每次扣 2","研发中心、综合部");
        add(rows,"CUSTOMER","客户满意度","投诉 0 次",10,"投诉及书面表扬","投诉按级别扣 1、2、5，书面表扬每项加 2 至 5","综合部、总经办");
        add(rows,"PROPOSAL","合理化建议及提案","按制度认定",null,"当月认定分",revised?"逐条认定，当月合计最多 5 分":"单列加 0 至 5 分","综合部");
        return List.copyOf(rows);
    }

    private static String taskRule(int weight, boolean lead) {
        String reward = weight==20 ? "此项只扣不奖。"
                : "当月有效完成量超过 30 后每满 5 加 1 分，最多 5 分。实扣合计为零（含全部免扣）时，有计划日期的完成量按相同阶梯再奖励，最多 5 分。";
        return "每项每逾期一天扣 0.5 分，跨月只计本月，暂停照扣。缺计划日期不扣，完成仍计工作量。"
                + reward + "个人汇总后限于 0 至基础分两倍，再向下取整。"
                + (lead?"本人及全部同类组员的个人分取平均后再向下取整，含无任务人员，排除其他组长。":"");
    }

    private static void add(List<ReviewTemplateRow> rows,String code,String name,String target,Integer weight,
                            String formula,String method,String provider) {
        rows.add(new ReviewTemplateRow(code,weight==null?"加分项":"考核项",String.valueOf(rows.size()+1),
            name,target,null,formula,weight,method,provider,null,"尚未核算"));
    }
}
