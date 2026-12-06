package com.mcpserver.sql;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 只读模式下 EXPLAIN ANALYZE 的写操作绕过。 */
class SqlGuardReadOnlyTest {

    @Test
    void rejectsExplainAnalyzeOnWriteStatement() {
        assertThrows(IllegalArgumentException.class,
                () -> SqlGuard.validate("EXPLAIN ANALYZE DELETE FROM chat_sessions", true));
        assertThrows(IllegalArgumentException.class,
                () -> SqlGuard.validate("EXPLAIN (ANALYZE, BUFFERS) UPDATE chat_sessions SET title = 'x'", true));
    }

    @Test
    void allowsExplainAnalyzeOnPureQuery() {
        assertDoesNotThrow(() -> SqlGuard.validate("EXPLAIN ANALYZE SELECT 1", true));
        assertDoesNotThrow(() -> SqlGuard.validate("EXPLAIN ANALYZE WITH t AS (SELECT 1) SELECT * FROM t", true));
    }

    @Test
    void writableSourceStillAllowsExplainAnalyzeOnWrite() {
        assertDoesNotThrow(() -> SqlGuard.validate("EXPLAIN ANALYZE DELETE FROM chat_sessions", false));
    }
}
