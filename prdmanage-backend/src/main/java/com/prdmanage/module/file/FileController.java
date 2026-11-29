package com.prdmanage.module.file;

import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.Result;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/files")
class FileController {

    private final FileUploadService uploads;
    private final PrivateFileResponses files;
    private final FileCleanupService cleanup;

    FileController(FileUploadService uploads, PrivateFileResponses files, FileCleanupService cleanup) {
        this.uploads = uploads;
        this.files = files;
        this.cleanup = cleanup;
    }

    @PostMapping(path = "/uploads", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    Result<FileUploadService.Upload> upload(@AuthenticationPrincipal CurrentUser actor,
                                            @RequestParam String uploadPurpose,
                                            @RequestParam MultipartFile file) {
        return Result.ok(uploads.upload(requireActor(actor), purpose(uploadPurpose), file));
    }

    @GetMapping("/{fileId}/content")
    ResponseEntity<InputStreamResource> download(@AuthenticationPrincipal CurrentUser actor, @PathVariable String fileId) {
        return files.download(requireActor(actor), positiveId(fileId));
    }

    @GetMapping("/{fileId}/preview")
    ResponseEntity<byte[]> preview(@AuthenticationPrincipal CurrentUser actor, @PathVariable String fileId) {
        return files.preview(requireActor(actor), positiveId(fileId));
    }

    @PostMapping("/cleanup")
    Result<FileCleanupService.CleanupResult> cleanup(@AuthenticationPrincipal CurrentUser actor) {
        if (!requireActor(actor).systemAdmin()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "只有系统管理员可清理文件");
        }
        return Result.ok(cleanup.clean());
    }

    private static UploadPurpose purpose(String value) {
        try {
            return UploadPurpose.valueOf(value);
        } catch (IllegalArgumentException failure) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "UNSUPPORTED_UPLOAD_PURPOSE", "不支持此上传用途");
        }
    }

    private static long positiveId(String value) {
        if (value.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException ignored) {
                // Report malformed IDs through the common API contract.
            }
        }
        throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "文件 ID 格式无效");
    }

    private static CurrentUser requireActor(CurrentUser actor) {
        if (actor == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "请先登录");
        }
        return actor;
    }
}
