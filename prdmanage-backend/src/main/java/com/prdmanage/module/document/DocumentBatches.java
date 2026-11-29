package com.prdmanage.module.document;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.common.CurrentUser;
import com.prdmanage.common.RequestIds;
import com.prdmanage.module.document.DocumentTypes.Batch;
import com.prdmanage.module.document.DocumentTypes.BatchError;
import com.prdmanage.module.document.DocumentTypes.BatchItem;
import com.prdmanage.module.document.DocumentTypes.BatchResult;
import com.prdmanage.module.document.DocumentTypes.Create;
import com.prdmanage.module.document.DocumentTypes.ItemStatus;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Service
class DocumentBatches {

    private static final int MAX_BODY_BYTES = 4 * 1024 * 1024;
    private static final Logger LOG = LoggerFactory.getLogger(DocumentBatches.class);
    private final DocumentWrites writes;
    private final DocumentCommands commands;
    private final ObjectMapper mapper;
    private final Validator validator;

    DocumentBatches(DocumentWrites writes, DocumentCommands commands, ObjectMapper mapper, Validator validator) {
        this.writes = writes;
        this.commands = commands;
        this.mapper = mapper;
        this.validator = validator;
    }

    BatchResult write(CurrentUser actor, HttpServletRequest request) {
        List<Create> inputs = read(request).items().stream().map(commands::validate).toList();
        return new BatchResult(inputs.stream().map(item -> writeItem(actor, item, RequestIds.get(request))).toList());
    }

    private Batch read(HttpServletRequest request) {
        if (request.getContentLengthLong() > MAX_BODY_BYTES) throw DocumentErrors.batchTooLarge();
        try {
            byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
            if (body.length > MAX_BODY_BYTES) throw DocumentErrors.batchTooLarge();
            var input = mapper.readerFor(Batch.class).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .<Batch>readValue(body);
            if (input == null || !validator.validate(input).isEmpty()) throw DocumentErrors.invalidBatch();
            return input;
        } catch (IOException failure) {
            throw DocumentErrors.invalidBatch();
        }
    }

    private BatchItem writeItem(CurrentUser actor, Create input, String requestId) {
        try {
            return new BatchItem(input.clientRequestId(), ItemStatus.SUCCESS, writes.create(actor, input), null);
        } catch (ApiException failure) {
            return failed(input, failure.status().value(), failure.errorCode(), failure.getMessage(), failure.details());
        } catch (DuplicateKeyException failure) {
            return failed(input, 409, "DUPLICATE_RECORD", "重复记录", Map.of());
        } catch (ConcurrencyFailureException | DataAccessResourceFailureException failure) {
            return failed(input, 503, "RETRYABLE_TRANSACTION_ERROR", "操作暂时无法完成，请稍后重试", Map.of());
        } catch (RuntimeException failure) {
            LOG.error("requestId={} exception={}", requestId, failure.getClass().getName());
            return failed(input, 500, "INTERNAL_ERROR", "服务器处理请求失败", Map.of());
        }
    }

    private static BatchItem failed(Create input, int status, String code, String message, Map<String, ?> details) {
        return new BatchItem(input.clientRequestId(), ItemStatus.FAILED, null, new BatchError(status, code, message, details));
    }
}
