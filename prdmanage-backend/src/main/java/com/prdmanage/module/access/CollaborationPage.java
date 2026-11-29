package com.prdmanage.module.access;

import com.prdmanage.common.ApiException;
import java.util.List;
import org.springframework.http.HttpStatus;

public record CollaborationPage(int number, int size) {

    public CollaborationPage {
        if (number < 1 || !List.of(10, 20, 50, 100).contains(size)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "页码或每页条数无效");
        }
    }

    public long offset() {
        return (number - 1L) * size;
    }
}
