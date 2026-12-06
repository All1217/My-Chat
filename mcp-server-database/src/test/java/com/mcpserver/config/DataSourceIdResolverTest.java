package com.mcpserver.config;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 数据源 id 容错解析：空值 / 精确 / 大小写 / 唯一前缀 / 方言名 / 未知。 */
class DataSourceIdResolverTest {

    private static final List<String> IDS = List.of("pg_local", "mysql_local");

    private static final Map<String, String> DIALECTS = Map.of(
            "pg_local", "postgresql",
            "mysql_local", "mysql");

    @Test
    void blankFallsBackToDefault() {
        assertEquals("pg_local", DataSourceIdResolver.resolve(null, IDS, DIALECTS, "pg_local"));
        assertEquals("pg_local", DataSourceIdResolver.resolve("   ", IDS, DIALECTS, "pg_local"));
    }

    @Test
    void exactIdWins() {
        assertEquals("mysql_local", DataSourceIdResolver.resolve("mysql_local", IDS, DIALECTS, "pg_local"));
    }

    @Test
    void caseAndWhitespaceInsensitive() {
        assertEquals("mysql_local", DataSourceIdResolver.resolve("  MYSQL_LOCAL  ", IDS, DIALECTS, "pg_local"));
    }

    @Test
    void uniquePrefixResolves() {
        assertEquals("pg_local", DataSourceIdResolver.resolve("pg", IDS, DIALECTS, "mysql_local"));
    }

    @Test
    void dialectNameResolvesWhenUnique() {
        assertEquals("pg_local", DataSourceIdResolver.resolve("postgresql", IDS, DIALECTS, "mysql_local"));
        assertEquals("pg_local", DataSourceIdResolver.resolve("postgres", IDS, DIALECTS, "mysql_local"));
        assertEquals("mysql_local", DataSourceIdResolver.resolve("mysql", IDS, DIALECTS, "pg_local"));
    }

    @Test
    void unknownIdListsAvailableAndDefault() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> DataSourceIdResolver.resolve("oracle", IDS, DIALECTS, "pg_local"));
        assertTrue(e.getMessage().contains("pg_local"), "错误信息应含可用 id：" + e.getMessage());
        assertTrue(e.getMessage().contains("mysql_local"), "错误信息应含可用 id：" + e.getMessage());
        assertTrue(e.getMessage().contains("默认: pg_local"), "错误信息应含默认 id：" + e.getMessage());
    }

    @Test
    void ambiguousPrefixFailsLoudly() {
        List<String> ids = List.of("pg_a", "pg_b");
        Map<String, String> dialects = Map.of("pg_a", "postgresql", "pg_b", "postgresql");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> DataSourceIdResolver.resolve("pg", ids, dialects, "pg_a"));
        assertTrue(e.getMessage().contains("pg_a"), e.getMessage());
        assertTrue(e.getMessage().contains("pg_b"), e.getMessage());
    }
}
