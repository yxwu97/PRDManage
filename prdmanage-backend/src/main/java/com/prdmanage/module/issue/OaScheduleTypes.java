package com.prdmanage.module.issue;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.JsonNode;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.BusinessClock;
import java.time.*;
import java.util.List;
import org.springframework.http.HttpStatus;

public final class OaScheduleTypes {
    private OaScheduleTypes() {}
    static final List<String> FLOWS=List.of("COM04","SER01","BSAL05","BSCM04","SER02");
    record Command(boolean enabled,LocalTime time,long version) {}
    record Plan(boolean enabled,LocalTime dailyTime,LocalDateTime nextDueAt,long version,
                Long authorizedBy,LocalDateTime updatedAt) {}
    record Success(String workflowType,LocalDateTime lastSuccessAt) {}
    record Settings(boolean enabled,String dailyTime,String timeZone,LocalDateTime nextDueAt,
                    long version,LocalDateTime updatedAt,Round latestRound,List<Success> lastSuccesses) {}
    record Round(long roundId,LocalDate businessDate,LocalDateTime plannedAt,LocalDateTime startedAt,
                 LocalDateTime finishedAt,String trigger,long scheduleVersion,String state,String reasonCode) {}
    record Detail(@JsonUnwrapped Round round,List<Item> items) {}
    record Item(String workflowType,String dateKind,LocalDate startDate,Long configVersion,Long runId,
                LocalDateTime startedAt,LocalDateTime finishedAt,LocalDateTime lastSuccessAt,String state,
                Integer createdCount,Integer updatedCount,Integer unchangedCount,Integer failedCount,String reasonCode) {
        @com.fasterxml.jackson.annotation.JsonProperty("reason")
        public String reason() {
            if (reasonCode==null) return null;
            return switch(reasonCode) {
                case "MISSED" -> "错过计划分钟，按需手动补采";
                case "DISABLED" -> "此类型已停用";
                case "BUSY" -> "已有同类型批次运行";
                case "NOT_CONFIGURED" -> "此类型尚未配置";
                case "AUTH_REVOKED" -> "计划责任人已失权，请管理员重新保存";
                case "INVALID_CONFIG" -> "请核对本类型同步配置";
                case "INTERRUPTED" -> "服务重启，任务中断";
                case "DISPATCH_FAILED" -> "未能启动同步任务";
                case "NO_DATA" -> "同步成功，未返回数据";
                case "TIMEOUT" -> "OA 拉取超时";
                case "CANCELLED" -> "同步被取消";
                case "PARTIAL_FAILED" -> "部分记录失败，请查看批次";
                default -> "同步未完成，请核对批次";
            };
        }
    }

    static Command parse(JsonNode data) {
        if (data==null || !data.path("enabled").isBoolean()) throw invalid("请设置每日计划开关");
        String version=data.path("version").textValue();
        if (version==null || !version.matches("0|[1-9][0-9]{0,18}")) throw invalid("请提供有效的计划版本");
        boolean enabled=data.get("enabled").booleanValue();
        String value=data.path("dailyTime").textValue();
        if (data.hasNonNull("dailyTime") && value==null) throw invalid("请输入有效时间");
        if (value!=null && value.isEmpty()) value=null;
        if (enabled && value==null || value!=null && !value.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9]"))
            throw invalid("请按 HH:mm 设置每日时间");
        try {
            return new Command(enabled,value==null?null:LocalTime.parse(value),Long.parseLong(version));
        } catch (NumberFormatException ex) { throw invalid("计划版本超出范围"); }
    }

    static LocalDateTime next(LocalDateTime now,LocalTime time,boolean claimedToday) {
        var day=now.atOffset(ZoneOffset.UTC).atZoneSameInstant(BusinessClock.BUSINESS_ZONE).toLocalDate();
        var due=day.atTime(time).atZone(BusinessClock.BUSINESS_ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        return claimedToday || !due.isAfter(now) ? due.plusDays(1) : due;
    }
    static ApiException invalid(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,"INVALID_OA_SCHEDULE",message);
    }
}
