package com.prdmanage.module.performance.review;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;

/** Latest decision within a single review month. RESTORE has a reference and no fixed amount. */
public record ReviewAdjustmentDecision(Long changeId, BigDecimal fixedDeduction) {
    public record Key(long userId, String indicator, String sourceType, String sourceKey) {}

    public static BigDecimal parse(JsonNode command, BigDecimal originalDeduction) {
        if (originalDeduction == null || originalDeduction.signum() <= 0)
            throw ReviewErrors.invalid("仅可修正原扣分大于零的任务");
        String operation = command.path("operation").asText();
        if ("RESTORE".equals(operation)) {
            if (command.has("fixedDeduction")) throw ReviewErrors.invalid("恢复原值时不能填写核定分值");
            return null;
        }
        if (!"SET".equals(operation)) throw ReviewErrors.invalid("该任务操作无效");
        BigDecimal amount = decimal(command.path("fixedDeduction"));
        if (amount.signum() < 0 || amount.compareTo(originalDeduction) > 0)
            throw ReviewErrors.invalid("核定扣分不能为负或超过本条原扣分");
        return amount;
    }

    static BigDecimal decimal(JsonNode value) {
        if (!value.isNumber() || !Double.isFinite(value.doubleValue()))
            throw ReviewErrors.invalid("分值应为数字");
        BigDecimal amount = value.decimalValue().stripTrailingZeros();
        if (amount.scale() > 2) throw ReviewErrors.invalid("分值最多保留两位小数");
        return amount;
    }

    static BigDecimal original(int days) {
        return BigDecimal.valueOf(5L * days, 1);
    }

    BigDecimal effective(BigDecimal original) {
        return fixedDeduction == null ? original : original.min(fixedDeduction);
    }

    public static String limitReason(BigDecimal original, BigDecimal fixed) {
        return fixed != null && original != null && fixed.compareTo(original) > 0
            ? "调整后原扣分下降，实际扣分以当前原扣分为限" : null;
    }
}
