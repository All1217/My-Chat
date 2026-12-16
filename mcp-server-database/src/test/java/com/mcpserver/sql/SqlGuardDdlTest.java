package com.mcpserver.sql;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** execute_ddl 的表级 DDL 白名单与危险语句拦截。 */
class SqlGuardDdlTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "CREATE TABLE users (id INT PRIMARY KEY)",
            "CREATE UNIQUE INDEX idx_users_name ON users(name)",
            "CREATE VIEW v_users AS SELECT id FROM users",
            "CREATE TEMP TABLE tmp_users (id INT)",
            "CREATE OR REPLACE VIEW v_users AS SELECT 1",
            "ALTER TABLE users ADD COLUMN email TEXT",
            "DROP TABLE users",
            "DROP INDEX idx_users_name",
            "DROP VIEW v_users",
            "TRUNCATE TABLE users",
            "TRUNCATE users",
            "RENAME TABLE old_users TO users",
            "COMMENT ON TABLE users IS 'user table'",
            "COMMENT ON COLUMN users.id IS 'pk'"
    })
    void allowsTableIndexViewLevelDdl(String sql) {
        String validated = SqlGuard.validateDdl(sql);
        assertEquals(sql, validated);
    }

    @Test
    void stripsTrailingSemicolonAndWhitespace() {
        assertEquals("CREATE TABLE users (id INT)",
                SqlGuard.validateDdl("  CREATE TABLE users (id INT);  "));
        assertEquals("DROP TABLE users",
                SqlGuard.validateDdl("/* drop */ DROP TABLE users -- trailing\n"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "INSERT INTO users(name) VALUES ('a')",
            "UPDATE users SET name = 'b' WHERE id = 1",
            "DELETE FROM users WHERE id = 1",
            "MERGE INTO users USING src ON users.id = src.id WHEN MATCHED THEN DELETE",
            "REPLACE INTO users(id, name) VALUES (1, 'a')"
    })
    void rejectsDmlAndPointsToCrudTools(String sql) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> SqlGuard.validateDdl(sql));
        assertTrue(e.getMessage().contains("insert_row"), e.getMessage());
        assertTrue(e.getMessage().contains("update_row"), e.getMessage());
        assertTrue(e.getMessage().contains("delete_row"), e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT * FROM users",
            "WITH x AS (SELECT 1) SELECT * FROM x",
            "EXPLAIN SELECT 1",
            "SHOW TABLES",
            "DESCRIBE users"
    })
    void rejectsQueries(String sql) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> SqlGuard.validateDdl(sql));
        assertTrue(e.getMessage().contains("DDL"), e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CREATE DATABASE foo",
            "CREATE SCHEMA foo",
            "ALTER DATABASE foo SET ENCODING 'UTF8'",
            "ALTER SCHEMA foo RENAME TO bar",
            "DROP DATABASE postgres",
            "DROP SCHEMA foo",
            "ALTER SYSTEM SET work_mem = '64MB'",
            "GRANT ALL ON users TO public",
            "REVOKE ALL ON users FROM public",
            "CREATE ROLE foo",
            "DROP TABLE users; DROP TABLE orders",
            "CREATE TABLE users (id INT); DELETE FROM users"
    })
    void rejectsDatabaseSystemAndMultiStatementSql(String sql) {
        assertThrows(IllegalArgumentException.class, () -> SqlGuard.validateDdl(sql));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CREATE TABLE copycat (x TEXT) COPY copycat TO '/tmp/x'",
            "CREATE TABLE x (f TEXT) LOAD_FILE('/etc/passwd')",
            "CREATE TABLE x (f TEXT) INTO OUTFILE '/tmp/x'"
    })
    void rejectsFileDangerousSql(String sql) {
        assertThrows(IllegalArgumentException.class, () -> SqlGuard.validateDdl(sql));
    }

    @Test
    void rejectsBlankSql() {
        assertThrows(IllegalArgumentException.class, () -> SqlGuard.validateDdl("  /* only comment */ "));
        assertThrows(IllegalArgumentException.class, () -> SqlGuard.validateDdl(""));
        assertThrows(IllegalArgumentException.class, () -> SqlGuard.validateDdl(null));
    }

    @Test
    void rejectsCommentObfuscatedSystemStatement() {
        assertThrows(IllegalArgumentException.class,
                () -> SqlGuard.validateDdl("DR/**/OP SCHEMA foo"));
    }
}
