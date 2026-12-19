package com.mychat.service.knowledge.impl;

import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.jdbc.core.RowMapper;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PostgreSQL 关键词召回：SQL 结构、参数绑定、阈值与行映射。
 */
class PostgresKeywordRetrieverTest {

    private JdbcTemplate jdbcTemplate;
    private PostgresKeywordRetriever retriever;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        retriever = new PostgresKeywordRetriever(jdbcTemplate);
    }

    @Test
    @SuppressWarnings("unchecked")
    void buildsParameterizedSqlAndMapsRow() throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("content")).thenReturn("我们的服务等级协议 SLA 约定");
        when(rs.getString("summary")).thenReturn("SLA 摘要");
        when(rs.getString("filename")).thenReturn("sla.md");
        when(rs.getString("id")).thenReturn("chunk-1");
        when(rs.getString("document_id")).thenReturn("doc-1");
        when(rs.getString("kb_id")).thenReturn("kb-1");
        when(rs.getInt("matched_terms")).thenReturn(4);
        doAnswer(invocation -> {
            RowMapper<RetrievalHit> mapper = invocation.getArgument(2);
            return List.of(mapper.mapRow(rs, 0));
        }).when(jdbcTemplate).query(anyString(), any(PreparedStatementSetter.class), any(RowMapper.class));
        RetrievalRequest request = baseRequest("服务等级协议");
        request.setHybridKeywordTopK(9);
        request.setHybridKeywordMinMatch(0.4);

        List<RetrievalHit> hits = retriever.retrieve(request);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<PreparedStatementSetter> setterCaptor =
                ArgumentCaptor.forClass(PreparedStatementSetter.class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), setterCaptor.capture(), any(RowMapper.class));
        String sql = sqlCaptor.getValue();
        assertTrue(sql.contains("document_chunk"));
        assertTrue(sql.contains("document_meta"));
        assertTrue(sql.contains("ILIKE ? ESCAPE '\\'"));
        assertTrue(sql.contains("OR c.content ILIKE ? ESCAPE '\\'"));
        assertTrue(sql.contains("matched_terms >= ?"));
        assertTrue(sql.contains("ORDER BY matched_terms DESC, position ASC, id ASC"));
        PreparedStatement ps = mock(PreparedStatement.class);
        setterCaptor.getValue().setValues(ps);
        verify(ps).setString(1, "%服务%");
        verify(ps).setString(2, "%务等%");
        verify(ps).setString(3, "%等级%");
        verify(ps).setString(4, "%级协%");
        verify(ps).setString(5, "%协议%");
        verify(ps).setString(6, "kb-1");
        verify(ps).setString(7, "%服务%");
        verify(ps).setString(8, "%务等%");
        verify(ps).setString(9, "%等级%");
        verify(ps).setString(10, "%级协%");
        verify(ps).setString(11, "%协议%");
        verify(ps).setInt(12, 2);
        verify(ps).setInt(13, 9);

        RetrievalHit hit = hits.get(0);
        assertEquals("chunk-1", hit.getChunkId());
        assertEquals("doc-1", hit.getDocumentId());
        assertEquals("kb-1", hit.getKbId());
        assertEquals("sla.md", hit.getFilename());
        assertEquals("我们的服务等级协议 SLA 约定", hit.getText());
        assertEquals("SLA 摘要", hit.getSummary());
        assertEquals(0.8, hit.getKeywordScore(), 1e-9);
        assertEquals(0.8, hit.getScore(), 1e-9);
        assertNull(hit.getVectorScore());
        assertEquals(List.of("keyword"), hit.getRetrievalSources());
        assertEquals(1, hit.getRank());
        assertEquals(RetrievalHit.KIND_CHUNK, hit.getKind());
    }

    @Test
    void emptyTermsSkipDatabase() {
        RetrievalRequest request = baseRequest("the of");

        assertTrue(retriever.retrieve(request).isEmpty());
        verify(jdbcTemplate, never()).query(anyString(), any(PreparedStatementSetter.class), any(RowMapper.class));
    }

    @Test
    void blankRequestReturnsEmpty() {
        RetrievalRequest request = new RetrievalRequest();
        assertTrue(retriever.retrieve(request).isEmpty());
        assertTrue(retriever.retrieve(null).isEmpty());
    }

    private static RetrievalRequest baseRequest(String query) {
        RetrievalRequest request = new RetrievalRequest();
        request.setKbId("kb-1");
        request.setQuery(query);
        return request;
    }
}
