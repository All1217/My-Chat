package com.mcpserver;

import com.mcpserver.config.DataSourceContext;
import com.mcpserver.config.DataSourceRegistry;
import com.mcpserver.service.ConnectionInfoService;
import com.mcpserver.service.DatabaseQueryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MySQL 活库冒烟：需 MYSQL_SMOKE=true 且 datasources.yaml 中的 mysql_local 可连。
 * 密码通过环境变量 MYSQL_PASS 注入，勿写进仓库。
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "MYSQL_SMOKE", matches = "true")
class MysqlLiveSmokeTest {

    @Autowired
    private DataSourceRegistry registry;

    @Autowired
    private DatabaseQueryService queryService;

    private DataSourceContext mysql() {
        return registry.get("mysql_local");
    }

    @Test
    void connectionInfoIsMysql() {
        Map<String, Object> snap = ConnectionInfoService.snapshot(mysql());
        assertEquals("mysql", snap.get("dialect"));
        assertEquals("mysql_local", snap.get("datasourceId"));
        assertTrue(Boolean.TRUE.equals(snap.get("readOnly")));
    }

    @Test
    void listSchemasAndShowTables() {
        List<Map<String, Object>> schemas = mysql().catalogDialect().listSchemas();
        assertNotNull(schemas);
        Map<String, Object> show = queryService.execute("mysql_local", "SHOW DATABASES", 50);
        assertEquals("query", show.get("kind"));
        assertTrue(((Number) show.get("count")).intValue() > 0);
    }

    @Test
    void rejectsWriteInReadOnly() {
        assertThrows(IllegalArgumentException.class,
                () -> queryService.execute("mysql_local", "CREATE TABLE mcp_smoke_should_fail(id INT)", null));
    }

    @Test
    void flywaySoftWhenMissing() {
        Map<String, Object> flyway = mysql().catalogDialect().flywayStatus();
        assertTrue(flyway.containsKey("available"));
    }
}
