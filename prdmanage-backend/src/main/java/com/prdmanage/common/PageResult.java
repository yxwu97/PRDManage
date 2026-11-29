package com.prdmanage.common;

import java.util.List;

public record PageResult<T>(List<T> items, int total, int pageNum, int pageSize) {
}
