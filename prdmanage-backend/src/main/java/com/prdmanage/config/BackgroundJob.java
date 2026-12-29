package com.prdmanage.config;

/** Short, non-blocking check. Job implementations own their worker lifecycle. */
public interface BackgroundJob {
    enum Kind { OA, REVIEW }
    Kind kind();
    void tick();
}
