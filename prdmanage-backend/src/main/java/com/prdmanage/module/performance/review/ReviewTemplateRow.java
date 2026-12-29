package com.prdmanage.module.performance.review;

import java.math.BigDecimal;

public record ReviewTemplateRow(String indicator, String category, String number, String name, String target,
        String actual, String formula, Integer weight, String method, String provider, BigDecimal score, String reason) {}
