package com.prdmanage.module.file;

import java.time.LocalDateTime;

record StoredFile(long id, String storageKey, String originalName, UploadPurpose purpose, String mediaType,
                  Long sizeBytes, long uploadedBy, FileState state, LocalDateTime expiresAt) {
}
