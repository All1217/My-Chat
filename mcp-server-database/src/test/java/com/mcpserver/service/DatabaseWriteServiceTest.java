package com.mcpserver.service;

import com.mcpserver.catalog.CatalogDialect;
import com.mcpserver.config.DataSourceContext;
import com.mcpserver.config.DataSourceDef;
import com.mcpserver.config.DataSourceRegistry;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 写服务的事务、超时与错误路径（JDBC 用 mock，避免真实连库）。 */
class DatabaseWriteServiceTest {

    private DataSourceWriteFixture fixture;

    /** 为每个测试组装 mock 数据源/连接/上下文。 */
    private static final class DataSourceWriteFixture {
        final DatabaseWriteService service;
        final DataSourceContext ctx;
        final HikariDataSource dataSource;
        final Connection connection;

        @SuppressWarnings("unchecked")
        DataSourceWriteFixture() throws SQLException {
            DataSourceRegistry registry = mock(DataSourceRegistry.class);
            ctx = mock(DataSourceContext.class);
            dataSource = mock(HikariDataSource.class);
            connection = mock(Connection.class);

            DataSourceDef def = new DataSourceDef();
            def.setId("rw_local");
            def.setName("可写测试源");
            def.setDialect("postgresql");
            def.setJdbcUrl("jdbc:postgresql://localhost:5432/postgres");

            CatalogDialect dialect = mock(CatalogDialect.class);
            when(dialect.defaultSchema()).thenReturn("public");
            when(ctx.def()).thenReturn(def);
            when(ctx.id()).thenReturn("rw_local");
            when(ctx.name()).thenReturn("可写测试源");
            when(ctx.dialect()).thenReturn("postgresql");
            when(ctx.isMysql()).thenReturn(false);
            when(ctx.readOnly()).thenReturn(false);
            when(ctx.maxRows()).thenReturn(200);
            when(ctx.maxCellLength()).thenReturn(500);
            when(ctx.queryTimeoutSeconds()).thenReturn(15);
            when(ctx.catalogDialect()).thenReturn(dialect);
            when(ctx.dataSource()).thenReturn(dataSource);
            when(dataSource.getConnection()).thenReturn(connection);
            when(connection.getAutoCommit()).thenReturn(true);

            doAnswer(invocation -> {
                java.util.function.Function<DataSourceContext, Object> action = invocation.getArgument(1);
                return action.apply(ctx);
            }).when(registry).call(eq("rw_local"), any());

            service = new DatabaseWriteService(registry);
        }
    }

    private static Map<String, Object> row(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            out.put((String) pairs[i], pairs[i + 1]);
        }
        return out;
    }

    @BeforeEach
    void setUp() throws SQLException {
        fixture = new DataSourceWriteFixture();
    }

    @Test
    void batchDmlAppliesSourceQueryTimeoutAndCommits() throws Exception {
        PreparedStatement ps = mock(PreparedStatement.class);
        when(ps.executeUpdate()).thenReturn(1);
        when(fixture.connection.prepareStatement(anyString())).thenReturn(ps);

        Map<String, Object> out = fixture.service.insertRows("rw_local", "public", "users",
                List.of(row("name", "a")));

        assertEquals(1, out.get("affectedRows"));
        assertEquals(1, out.get("itemCount"));
        verify(ps).setQueryTimeout(15);
        verify(fixture.connection).setAutoCommit(false);
        verify(fixture.connection).commit();
        verify(fixture.connection).setAutoCommit(true);
        verify(fixture.connection, never()).rollback();
    }

    @Test
    void errorDuringBatchRollsBackBeforeRestoringAutoCommit() throws Exception {
        PreparedStatement ps1 = mock(PreparedStatement.class);
        PreparedStatement ps2 = mock(PreparedStatement.class);
        when(ps1.executeUpdate()).thenReturn(1);
        when(ps2.executeUpdate()).thenThrow(new AssertionError("boom"));
        when(fixture.connection.prepareStatement(anyString())).thenReturn(ps1, ps2);

        assertThrows(AssertionError.class,
                () -> fixture.service.insertRows("rw_local", "public", "users",
                        List.of(row("name", "a"), row("name", "b"))));

        InOrder order = inOrder(fixture.connection);
        order.verify(fixture.connection).rollback();
        order.verify(fixture.connection).setAutoCommit(true);
        verify(fixture.connection, never()).commit();
    }

    @Test
    void rollbackFailureIsReportedInsteadOfClaimingFullRollback() throws Exception {
        PreparedStatement ps1 = mock(PreparedStatement.class);
        PreparedStatement ps2 = mock(PreparedStatement.class);
        when(ps1.executeUpdate()).thenReturn(1);
        when(ps2.executeUpdate()).thenThrow(new SQLException("constraint violated"));
        when(fixture.connection.prepareStatement(anyString())).thenReturn(ps1, ps2);
        org.mockito.Mockito.doThrow(new SQLException("rollback failed"))
                .when(fixture.connection).rollback();

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> fixture.service.insertRows("rw_local", "public", "users",
                        List.of(row("name", "a"), row("name", "b"))));

        assertTrue(e.getMessage().contains("回滚失败"), e.getMessage());
        assertTrue(e.getMessage().contains("数据可能部分已提交"), e.getMessage());
        assertTrue(!e.getMessage().contains("已回滚全部"), e.getMessage());
        // Spring AI 的 MCP 回调会取最深 cause 的消息返回；不应挂 cause 链覆盖我们面向 AI 的错误提示
        assertNull(e.getCause());
        assertTrue(e.getSuppressed().length == 1, "原始异常应保留在 suppressed 中");
        verify(fixture.connection).setAutoCommit(true);
    }

    @Test
    void batchItemFailureMessageNamesItemAndKeepsCauseOutOfChain() throws Exception {
        PreparedStatement ps1 = mock(PreparedStatement.class);
        PreparedStatement ps2 = mock(PreparedStatement.class);
        when(ps1.executeUpdate()).thenReturn(1);
        when(ps2.executeUpdate()).thenThrow(new SQLException("constraint violated"));
        when(fixture.connection.prepareStatement(anyString())).thenReturn(ps1, ps2);

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> fixture.service.insertRows("rw_local", "public", "users",
                        List.of(row("name", "a"), row("name", "b"))));

        assertTrue(e.getMessage().contains("第 2 项"), e.getMessage());
        assertTrue(e.getMessage().contains("已回滚全部"), e.getMessage());
        assertTrue(e.getMessage().contains("constraint violated"), e.getMessage());
        assertNull(e.getCause());
        verify(fixture.connection).rollback();
    }
}
