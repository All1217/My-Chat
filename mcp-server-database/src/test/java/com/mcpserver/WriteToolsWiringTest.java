package com.mcpserver;

import com.mcpserver.service.DatabaseTools;
import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.method.tool.utils.McpJsonSchemaGenerator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 写工具装配：只读源拒绝、execute_sql 固定只读、参数校验在连库前完成。 */
@SpringBootTest(properties = {
        "spring.config.import=optional:file:src/test/resources/datasources-write-test.yaml",
        "app.database.probe-on-startup=false"
})
class WriteToolsWiringTest {

    @Autowired
    private DatabaseTools tools;

    private static Map<String, Object> row(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            out.put((String) pairs[i], pairs[i + 1]);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    @Test
    void listDatasourcesExposesReadOnlyFlag() {
        Map<String, Object> out = tools.listDatasources();
        List<Map<String, Object>> items = (List<Map<String, Object>>) out.get("datasources");
        Map<String, Object> ro = items.stream().filter(i -> "ro_local".equals(i.get("id"))).findFirst().orElseThrow();
        Map<String, Object> rw = items.stream().filter(i -> "rw_local".equals(i.get("id"))).findFirst().orElseThrow();
        assertEquals(Boolean.TRUE, ro.get("readOnly"));
        assertEquals(Boolean.FALSE, rw.get("readOnly"));
    }

    @Test
    void executeSqlRejectsWriteEvenOnWritableSource() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> tools.executeSql("rw_local", "INSERT INTO t(id) VALUES (1)", null));
        assertTrue(e.getMessage().contains("只读"), e.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> tools.executeSql("rw_local", "UPDATE t SET id = 2 WHERE id = 1", null));
        assertThrows(IllegalArgumentException.class,
                () -> tools.executeSql("rw_local", "DELETE FROM t WHERE id = 1", null));
        assertThrows(IllegalArgumentException.class,
                () -> tools.executeSql("rw_local", "CREATE TABLE t(id INT)", null));
    }

    @Test
    void readOnlySourceRejectsAllWriteToolsBeforeConnecting() {
        IllegalArgumentException insert = assertThrows(IllegalArgumentException.class,
                () -> tools.insertRow("ro_local", null, "t", List.of(row("id", 1))));
        assertTrue(insert.getMessage().contains("ro_local"), insert.getMessage());
        assertTrue(insert.getMessage().contains("只读"), insert.getMessage());

        IllegalArgumentException update = assertThrows(IllegalArgumentException.class,
                () -> tools.updateRow("ro_local", null, "t",
                        List.of(row("where", row("id", 1), "values", row("name", "x")))));
        assertTrue(update.getMessage().contains("只读"), update.getMessage());

        IllegalArgumentException delete = assertThrows(IllegalArgumentException.class,
                () -> tools.deleteRow("ro_local", null, "t", List.of(row("where", row("id", 1)))));
        assertTrue(delete.getMessage().contains("只读"), delete.getMessage());

        IllegalArgumentException ddl = assertThrows(IllegalArgumentException.class,
                () -> tools.executeDdl("ro_local", "CREATE TABLE t(id INT)"));
        assertTrue(ddl.getMessage().contains("ro_local"), ddl.getMessage());
        assertTrue(ddl.getMessage().contains("只读"), ddl.getMessage());
    }

    @Test
    void insertValidatesItemsBeforeConnecting() {
        IllegalArgumentException empty = assertThrows(IllegalArgumentException.class,
                () -> tools.insertRow("rw_local", null, "t", List.of()));
        assertTrue(empty.getMessage().contains("items") || empty.getMessage().contains("不能为空"), empty.getMessage());

        List<Map<String, Object>> tooMany = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            tooMany.add(row("id", i));
        }
        IllegalArgumentException over = assertThrows(IllegalArgumentException.class,
                () -> tools.insertRow("rw_local", null, "t", tooMany));
        assertTrue(over.getMessage().contains("100"), over.getMessage());
    }

    @Test
    void updateAndDeleteRequireWhereAndValuesBeforeConnecting() {
        IllegalArgumentException updateMissingWhere = assertThrows(IllegalArgumentException.class,
                () -> tools.updateRow("rw_local", null, "t",
                        List.of(row("values", row("name", "x")))));
        assertTrue(updateMissingWhere.getMessage().contains("where"), updateMissingWhere.getMessage());
        assertTrue(updateMissingWhere.getMessage().contains("第 1 项"), updateMissingWhere.getMessage());

        IllegalArgumentException updateMissingValues = assertThrows(IllegalArgumentException.class,
                () -> tools.updateRow("rw_local", null, "t",
                        List.of(row("where", row("id", 1)))));
        assertTrue(updateMissingValues.getMessage().contains("values"), updateMissingValues.getMessage());

        IllegalArgumentException deleteMissingWhere = assertThrows(IllegalArgumentException.class,
                () -> tools.deleteRow("rw_local", null, "t", List.of(row("id", 1))));
        assertTrue(deleteMissingWhere.getMessage().contains("where"), deleteMissingWhere.getMessage());
    }

    @Test
    void executeDdlRejectsDmlAndBlockedDdlBeforeConnecting() {
        IllegalArgumentException dml = assertThrows(IllegalArgumentException.class,
                () -> tools.executeDdl("rw_local", "INSERT INTO t(id) VALUES (1)"));
        assertTrue(dml.getMessage().contains("insert_row"), dml.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> tools.executeDdl("rw_local", "SELECT * FROM t"));
        assertThrows(IllegalArgumentException.class,
                () -> tools.executeDdl("rw_local", "DROP DATABASE app"));
        assertThrows(IllegalArgumentException.class,
                () -> tools.executeDdl("rw_local", "CREATE TABLE a(id INT); DROP TABLE b"));
    }

    @Test
    void connectionInfoReportsWritableSource() {
        @SuppressWarnings("unchecked")
        Map<String, Object> conn = (Map<String, Object>) tools.connectionInfo("rw_local").get("connection");
        assertEquals(Boolean.FALSE, conn.get("readOnly"));
        assertEquals("rw_local", conn.get("datasourceId"));
    }

    @Test
    void writeToolSchemasExposeStructuredItemsArray() throws Exception {
        Method insert = DatabaseTools.class.getMethod("insertRow",
                String.class, String.class, String.class, List.class);
        String insertSchema = McpJsonSchemaGenerator.generateForMethodInput(insert);
        assertTrue(insertSchema.contains("\"items\""), insertSchema);
        assertTrue(insertSchema.contains("\"array\""), insertSchema);
        assertTrue(insertSchema.contains("\"object\""), insertSchema);
        assertTrue(insertSchema.contains("table"), insertSchema);
        assertTrue(insertSchema.contains("schema"), insertSchema);

        Method update = DatabaseTools.class.getMethod("updateRow",
                String.class, String.class, String.class, List.class);
        assertTrue(McpJsonSchemaGenerator.generateForMethodInput(update).contains("\"items\""));
        Method delete = DatabaseTools.class.getMethod("deleteRow",
                String.class, String.class, String.class, List.class);
        assertTrue(McpJsonSchemaGenerator.generateForMethodInput(delete).contains("\"items\""));

        Method ddl = DatabaseTools.class.getMethod("executeDdl", String.class, String.class);
        String ddlSchema = McpJsonSchemaGenerator.generateForMethodInput(ddl);
        assertTrue(ddlSchema.contains("\"sql\""), ddlSchema);
    }

    @Test
    void blankTableIsRejectedBeforeSchemaResolutionOrConnection() {
        IllegalArgumentException insert = assertThrows(IllegalArgumentException.class,
                () -> tools.insertRow("rw_local", null, "  ", List.of(row("id", 1))));
        assertTrue(insert.getMessage().contains("表名"), insert.getMessage());
        assertFalse(insert.getMessage().contains("database"), insert.getMessage());

        IllegalArgumentException update = assertThrows(IllegalArgumentException.class,
                () -> tools.updateRow("rw_local", null, "", List.of(row("where", row("id", 1), "values", row("name", "x")))));
        assertTrue(update.getMessage().contains("表名"), update.getMessage());

        IllegalArgumentException delete = assertThrows(IllegalArgumentException.class,
                () -> tools.deleteRow("rw_local", null, null, List.of(row("where", row("id", 1)))));
        assertTrue(delete.getMessage().contains("表名"), delete.getMessage());
    }

    @Test
    void toolAnnotationsMatchReadOnlySemantics() throws Exception {
        Method insert = DatabaseTools.class.getMethod("insertRow",
                String.class, String.class, String.class, List.class);
        Method update = DatabaseTools.class.getMethod("updateRow",
                String.class, String.class, String.class, List.class);
        Method delete = DatabaseTools.class.getMethod("deleteRow",
                String.class, String.class, String.class, List.class);
        Method ddl = DatabaseTools.class.getMethod("executeDdl", String.class, String.class);
        Method query = DatabaseTools.class.getMethod("executeSql", String.class, String.class, Integer.class);

        for (Method method : List.of(insert, update, delete, ddl)) {
            McpTool ann = method.getAnnotation(McpTool.class);
            assertFalse(ann.annotations().readOnlyHint(), method.getName());
            assertTrue(ann.annotations().destructiveHint(), method.getName());
            assertFalse(ann.annotations().idempotentHint(), method.getName());
        }
        McpTool queryAnn = query.getAnnotation(McpTool.class);
        assertTrue(queryAnn.annotations().readOnlyHint());
        assertFalse(queryAnn.annotations().destructiveHint());
        assertTrue(queryAnn.annotations().idempotentHint());
        assertTrue(queryAnn.description().contains("只读"));
    }
}
