package com.mcpserver;

import com.mcpserver.service.DatabaseTools;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 多数据源装配：清单正确加载、工具按 id 路由、错误信息自解释。 */
@SpringBootTest(properties = {
        // 用测试专属清单，与工作区的 datasources.yaml 解耦
        "spring.config.import=optional:file:src/test/resources/datasources-test.yaml",
        "app.database.probe-on-startup=false"
})
class DataSourceWiringTest {

    @Autowired
    private DatabaseTools tools;

    @SuppressWarnings("unchecked")
    private static Map<String, Object> connectionOf(Map<String, Object> toolResult) {
        return (Map<String, Object>) toolResult.get("connection");
    }

    @SuppressWarnings("unchecked")
    @Test
    void listsBothConfiguredDatasources() {
        Map<String, Object> out = tools.listDatasources();
        assertEquals("datasources", out.get("kind"));
        assertEquals(2, out.get("count"));
        assertEquals("pg_local", out.get("defaultDatasource"));

        List<Map<String, Object>> items = (List<Map<String, Object>>) out.get("datasources");
        assertEquals(2, items.size());
        assertTrue(items.stream().anyMatch(i -> "pg_local".equals(i.get("id"))));
        assertTrue(items.stream().anyMatch(i -> "mysql_local".equals(i.get("id"))));
        // 每个源都要带探活状态字段（关闭探活时为 unknown）
        items.forEach(i -> assertNotNull(i.get("state")));
    }

    @Test
    void connectionInfoEchoesRequestedDatasource() {
        Map<String, Object> pg = connectionOf(tools.connectionInfo("pg_local"));
        assertEquals("pg_local", pg.get("datasourceId"));
        assertEquals("postgresql", pg.get("dialect"));

        Map<String, Object> mysql = connectionOf(tools.connectionInfo("mysql_local"));
        assertEquals("mysql_local", mysql.get("datasourceId"));
        assertEquals("mysql", mysql.get("dialect"));
    }

    @Test
    void omittedDatasourceUsesDefault() {
        Map<String, Object> conn = connectionOf(tools.connectionInfo(null));
        assertEquals("pg_local", conn.get("datasourceId"));
    }

    @Test
    void prefixCaseAndDialectVariantsResolve() {
        assertEquals("pg_local", connectionOf(tools.connectionInfo("PG")).get("datasourceId"));
        assertEquals("pg_local", connectionOf(tools.connectionInfo("  pg_local  ")).get("datasourceId"));
        assertEquals("mysql_local", connectionOf(tools.connectionInfo("MYSQL_LOCAL")).get("datasourceId"));
        assertEquals("mysql_local", connectionOf(tools.connectionInfo("mysql")).get("datasourceId"));
    }

    @Test
    void unknownDatasourceListsAvailableIds() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> tools.executeSql("oracle", "SELECT 1", null));
        assertTrue(e.getMessage().contains("pg_local"), e.getMessage());
        assertTrue(e.getMessage().contains("mysql_local"), e.getMessage());
        assertTrue(e.getMessage().contains("默认: pg_local"), e.getMessage());
    }
}
