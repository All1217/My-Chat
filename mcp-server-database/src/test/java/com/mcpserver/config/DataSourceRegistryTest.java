package com.mcpserver.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 注册表构造期的配置校验与默认源容错解析。 */
class DataSourceRegistryTest {

    private DataSourceRegistry registry;

    @AfterEach
    void tearDown() {
        if (registry != null) {
            registry.destroy();
        }
    }

    /** 构造一条最小可用配置。 */
    private static DataSourceDef def(String id, String url) {
        DataSourceDef def = new DataSourceDef();
        def.setId(id);
        def.setJdbcUrl(url);
        def.setUsername("u");
        def.setPassword("p");
        return def;
    }

    /** 构造属性容器；关闭探活，避免单测连真实库。 */
    private static DatabaseMcpProperties props(String defaultId, DataSourceDef... defs) {
        DatabaseMcpProperties properties = new DatabaseMcpProperties();
        properties.setDefaultId(defaultId);
        properties.setProbeOnStartup(false);
        properties.setDatasources(new ArrayList<>(List.of(defs)));
        return properties;
    }

    @Test
    void defaultIdResolvesByUniquePrefix() {
        registry = new DataSourceRegistry(props("pg_local",
                def("pg_local_1", "jdbc:postgresql://localhost:5432/postgres"),
                def("mysql_local_1", "jdbc:mysql://localhost:3306/app")));
        assertEquals("pg_local_1", registry.defaultId());
    }

    @Test
    void unknownDefaultIdFallsBackToFirstSource() {
        registry = new DataSourceRegistry(props("oracle",
                def("pg_local_1", "jdbc:postgresql://localhost:5432/postgres"),
                def("mysql_local_1", "jdbc:mysql://localhost:3306/app")));
        assertEquals("pg_local_1", registry.defaultId());
    }

    @Test
    void blankDefaultIdUsesFirstSource() {
        registry = new DataSourceRegistry(props(null,
                def("pg_local_1", "jdbc:postgresql://localhost:5432/postgres")));
        assertEquals("pg_local_1", registry.defaultId());
    }

    @Test
    void duplicateIdStillFailsFast() {
        assertThrows(IllegalArgumentException.class,
                () -> new DataSourceRegistry(props(null,
                        def("pg_local", "jdbc:postgresql://localhost:5432/postgres"),
                        def("PG_LOCAL", "jdbc:postgresql://localhost:5432/postgres"))));
    }
}
