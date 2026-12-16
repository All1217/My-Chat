package com.mcpserver.sql;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 写 SQL 构建：标识符引用、参数化值、where 必填与 null 条件。 */
class WriteSqlBuilderTest {

    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            out.put((String) pairs[i], pairs[i + 1]);
        }
        return out;
    }

    @Test
    void quotesPostgresIdentifiersAndEscapesInnerQuotes() {
        assertEquals("\"users\"", WriteSqlBuilder.quoteIdentifier("users", false));
        assertEquals("\"we\"\"ird\"", WriteSqlBuilder.quoteIdentifier("we\"ird", false));
        assertEquals("\"public\"", WriteSqlBuilder.quoteIdentifier("public", false));
    }

    @Test
    void quotesMysqlIdentifiersAndEscapesInnerBackticks() {
        assertEquals("`users`", WriteSqlBuilder.quoteIdentifier("users", true));
        assertEquals("`we``ird`", WriteSqlBuilder.quoteIdentifier("we`ird", true));
    }

    @Test
    void rejectsBlankIdentifier() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> WriteSqlBuilder.quoteIdentifier("  ", false));
        assertTrue(e.getMessage().contains("标识符"));
    }

    @Test
    void buildsPostgresInsertWithParameters() {
        WriteSqlBuilder.SqlWithParams out = WriteSqlBuilder.buildInsert(false, "public", "users",
                map("name", "alice", "age", 18));
        assertEquals("INSERT INTO \"public\".\"users\" (\"name\", \"age\") VALUES (?, ?)", out.sql());
        assertEquals(List.of("alice", 18), out.params());
    }

    @Test
    void buildsMysqlInsertWithNullAndBoolean() {
        WriteSqlBuilder.SqlWithParams out = WriteSqlBuilder.buildInsert(true, "crmdb", "users",
                map("name", "bob", "enabled", true, "deleted_at", null));
        assertEquals("INSERT INTO `crmdb`.`users` (`name`, `enabled`, `deleted_at`) VALUES (?, ?, ?)", out.sql());
        List<Object> params = new ArrayList<>();
        params.add("bob");
        params.add(true);
        params.add(null);
        assertEquals(params, out.params());
    }

    @Test
    void buildsUpdateWithWhereParametersAfterSetParameters() {
        WriteSqlBuilder.SqlWithParams out = WriteSqlBuilder.buildUpdate(false, "public", "users",
                map("email", "a@b.c", "active", true),
                map("id", 7));
        assertEquals("UPDATE \"public\".\"users\" SET \"email\" = ?, \"active\" = ? WHERE \"id\" = ?", out.sql());
        assertEquals(List.of("a@b.c", true, 7), out.params());
    }

    @Test
    void updateWhereNullBecomesIsNullWithoutParameter() {
        WriteSqlBuilder.SqlWithParams out = WriteSqlBuilder.buildUpdate(true, "crmdb", "users",
                map("active", false),
                map("id", 7, "deleted_at", null));
        assertEquals("UPDATE `crmdb`.`users` SET `active` = ? WHERE `id` = ? AND `deleted_at` IS NULL", out.sql());
        assertEquals(List.of(false, 7), out.params());
    }

    @Test
    void buildsDeleteWithParametersAndNullCondition() {
        WriteSqlBuilder.SqlWithParams out = WriteSqlBuilder.buildDelete(false, "public", "users",
                map("id", 3, "remark", null));
        assertEquals("DELETE FROM \"public\".\"users\" WHERE \"id\" = ? AND \"remark\" IS NULL", out.sql());
        assertEquals(List.of(3), out.params());
    }

    @Test
    void rejectsEmptyInsertRow() {
        assertThrows(IllegalArgumentException.class,
                () -> WriteSqlBuilder.buildInsert(false, "public", "users", map()));
    }

    @Test
    void rejectsEmptyUpdateValuesOrWhere() {
        assertThrows(IllegalArgumentException.class,
                () -> WriteSqlBuilder.buildUpdate(false, "public", "users", map(), map("id", 1)));
        assertThrows(IllegalArgumentException.class,
                () -> WriteSqlBuilder.buildUpdate(false, "public", "users", map("name", "x"), map()));
    }

    @Test
    void rejectsEmptyDeleteWhere() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> WriteSqlBuilder.buildDelete(false, "public", "users", map()));
        assertTrue(e.getMessage().contains("where"), e.getMessage());
    }

    @Test
    void rejectsNonScalarValues() {
        assertThrows(IllegalArgumentException.class,
                () -> WriteSqlBuilder.buildInsert(false, "public", "users", map("tags", List.of("a"))));
        assertThrows(IllegalArgumentException.class,
                () -> WriteSqlBuilder.buildInsert(false, "public", "users", map("meta", map("k", "v"))));
        assertThrows(IllegalArgumentException.class,
                () -> WriteSqlBuilder.buildUpdate(false, "public", "users",
                        map("tags", List.of("a")), map("id", 1)));
        assertThrows(IllegalArgumentException.class,
                () -> WriteSqlBuilder.buildDelete(false, "public", "users", map("id", map("x", 1))));
    }

    @Test
    void rejectsBlankTableOrColumnNames() {
        assertThrows(IllegalArgumentException.class,
                () -> WriteSqlBuilder.buildInsert(false, "public", " ", map("name", "a")));
        assertThrows(IllegalArgumentException.class,
                () -> WriteSqlBuilder.buildInsert(false, "public", "users", map(" ", "a")));
        assertThrows(IllegalArgumentException.class,
                () -> WriteSqlBuilder.buildDelete(false, "public", "users", map("", 1)));
    }
}
