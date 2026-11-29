package com.prdmanage.module.document;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prdmanage.common.ApiException;
import com.prdmanage.module.access.TargetType;
import com.prdmanage.module.document.DocumentTypes.Append;
import com.prdmanage.module.document.DocumentTypes.Create;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class DocumentCommandsTest {

    private final DocumentCommands commands = new DocumentCommands(new ObjectMapper());

    @Test
    void normalizesVersionMetadataWithoutChangingTheRequestId() {
        var input = new Create(TargetType.RD_PROJECT, 1L, " 文档 ", 2L, " V1 ", 3L, " Req-a ", " ");
        var normalized = commands.validate(input);
        assertEquals("文档", normalized.name());
        assertEquals("V1", normalized.versionNo());
        assertEquals(" Req-a ", normalized.clientRequestId());
        assertNull(normalized.description());
        assertArrayEquals(commands.digest("CREATE", null, normalized),
                commands.digest("CREATE", null, commands.validate(normalized)));
    }

    @Test
    void idAndDescriptionAreValidatedByUtf8Bytes() {
        var maximum = new Append(0L, "V1", 1L, "文".repeat(21) + "a", "字".repeat(21845));
        assertEquals(64, commands.validate(maximum).clientRequestId().getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        var key = new Append(0L, "V1", 1L, "文".repeat(22), null);
        assertEquals("VALIDATION_FAILED", assertThrows(ApiException.class, () -> commands.validate(key)).errorCode());
        var description = new Append(0L, "V1", 1L, "request", "字".repeat(21846));
        assertThrows(ApiException.class, () -> commands.validate(description));
    }

    @Test
    void digestDistinguishesTheOperationObjectAndFile() {
        var input = new Append(0L, "V1", 1L, "key", null);
        var digest = commands.digest("APPEND", 2L, input);
        assertFalse(Arrays.equals(digest, commands.digest("APPEND", 3L, input)));
        assertFalse(Arrays.equals(digest, commands.digest("CREATE", 2L, input)));
        assertFalse(Arrays.equals(digest, commands.digest("APPEND", 2L, new Append(0L, "V1", 4L, "key", null))));
    }
}
