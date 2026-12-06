package com.mcpserver.catalog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** MySQL 结果归一化：is_unique 用布尔、空注释用 null，与 PG 方言保持一致。 */
class MysqlCatalogDialectTest {

    @Test
    void uniqueFlagBecomesBoolean() {
        assertEquals(Boolean.TRUE, MysqlCatalogDialect.normalizeUnique(1));
        assertEquals(Boolean.FALSE, MysqlCatalogDialect.normalizeUnique(0));
        assertEquals(Boolean.TRUE, MysqlCatalogDialect.normalizeUnique(1L));
        assertEquals(Boolean.TRUE, MysqlCatalogDialect.normalizeUnique(Boolean.TRUE));
        assertNull(MysqlCatalogDialect.normalizeUnique(null));
    }

    @Test
    void blankCommentBecomesNull() {
        assertNull(MysqlCatalogDialect.normalizeComment(""));
        assertNull(MysqlCatalogDialect.normalizeComment("   "));
        assertNull(MysqlCatalogDialect.normalizeComment(null));
        assertEquals("用户表", MysqlCatalogDialect.normalizeComment("用户表"));
    }

    @Test
    void uniqueFlagKeepsTruthiness() {
        assertTrue(MysqlCatalogDialect.normalizeUnique(2));
        assertFalse(MysqlCatalogDialect.normalizeUnique(0.0));
    }
}
