package com.prdmanage.module.comment;

import com.prdmanage.common.ApiException;
import java.util.Map;
import org.springframework.http.HttpStatus;

final class CommentErrors {

    private CommentErrors() {
    }

    static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED",
                message, Map.of("fieldErrors", Map.of(field, message)), null);
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "评论或对象不可访问");
    }

    static ApiException requestConflict() {
        return new ApiException(HttpStatus.CONFLICT, "REQUEST_ID_CONFLICT", "请求编号已用于其他评论内容");
    }

    static ApiException versionConflict() {
        return new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "评论已更新，请重新读取");
    }

    static ApiException forbidden() {
        return new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "无权操作这条评论");
    }

    static ApiException removed() {
        return new ApiException(HttpStatus.CONFLICT, "COMMENT_REMOVED", "评论已删除");
    }

    static ApiException depth() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "COMMENT_DEPTH_EXCEEDED", "回复超过最大层数");
    }

    static ApiException mentionUnavailable(long id) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MENTION_USER_UNAVAILABLE",
                "被提及人员已停用或不可访问", Map.of("userId", id), null);
    }
}
