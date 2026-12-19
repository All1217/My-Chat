package com.mychat.service.knowledge.impl;

import com.mychat.entity.po.KnowledgeBaseSettings;
import com.mychat.service.knowledge.KnowledgeMetadataFilters;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.spi.KeywordRetriever;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * PostgreSQL 关键词召回：应用侧切词 + 参数化 ILIKE 词覆盖，数据源为 document_chunk。
 */
@Slf4j
@Component
public class PostgresKeywordRetriever implements KeywordRetriever {

    private static final String SELECT_COLUMNS =
            "c.id, c.document_id, c.kb_id, c.content, c.summary, c.position, m.filename";

    private final JdbcTemplate jdbcTemplate;

    /** 注入 Spring JDBC 模板访问文档切段表。 */
    public PostgresKeywordRetriever(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 按关键词词覆盖度召回候选片段；数据库异常向上抛出由流水线降级。 */
    @Override
    public List<RetrievalHit> retrieve(RetrievalRequest request) {
        if (request == null || !StringUtils.hasText(request.getKbId())
                || !StringUtils.hasText(request.getQuery())) {
            return List.of();
        }
        List<String> terms = KeywordTermExtractor.extract(request.getQuery());
        if (terms.isEmpty()) {
            return List.of();
        }
        int candidateTopK = KnowledgeBaseSettings.hybridKeywordTopKOrDefault(request.getHybridKeywordTopK());
        if (Boolean.TRUE.equals(request.getRerankEnabled()) && request.getRerankCandidateTopK() != null) {
            int pool = Math.max(KnowledgeBaseSettings.MIN_RERANK_CANDIDATE_TOP_K,
                    Math.min(KnowledgeBaseSettings.MAX_RERANK_CANDIDATE_TOP_K,
                            request.getRerankCandidateTopK()));
            candidateTopK = Math.max(candidateTopK, pool);
        }
        final int topK = candidateTopK;
        double minMatch = KnowledgeBaseSettings.hybridKeywordMinMatchOrDefault(
                request.getHybridKeywordMinMatch());
        int requiredMatches = Math.max(1, (int) Math.ceil(terms.size() * minMatch));
        List<String> escaped = new ArrayList<>(terms.size());
        for (String term : terms) {
            escaped.add(KeywordTermExtractor.escapeLike(term));
        }
        String matchExpr = buildMatchExpression(escaped.size());
        String anyMatchExpr = buildAnyMatchExpression(escaped.size());
        List<String> arcFilters = KnowledgeMetadataFilters.arcValues(request.getMetadataFilters());
        String arcCondition = "";
        if (!arcFilters.isEmpty()) {
            arcCondition = " AND m.arc IN (" + String.join(",", java.util.Collections.nCopies(
                    arcFilters.size(), "?")) + ")";
        }
        String sql = "SELECT * FROM ("
                + "SELECT " + SELECT_COLUMNS + ", (" + matchExpr + ") AS matched_terms "
                + "FROM document_chunk c "
                + "LEFT JOIN document_meta m ON m.id = c.document_id "
                + "WHERE c.kb_id = ? AND (" + anyMatchExpr + ")" + arcCondition
                + ") keyword_hits "
                + "WHERE matched_terms >= ? "
                + "ORDER BY matched_terms DESC, position ASC, id ASC "
                + "LIMIT ?";
        PreparedStatementSetter setter = ps -> {
            int index = 1;
            for (String term : escaped) {
                ps.setString(index++, "%" + term + "%");
            }
            ps.setString(index++, request.getKbId().trim());
            for (String term : escaped) {
                ps.setString(index++, "%" + term + "%");
            }
            for (String arc : arcFilters) {
                ps.setString(index++, arc);
            }
            ps.setInt(index++, requiredMatches);
            ps.setInt(index++, topK);
        };
        RowMapper<RetrievalHit> mapper = (rs, rowNum) -> toHit(rs, rowNum + 1, terms.size());
        List<RetrievalHit> hits = jdbcTemplate.query(sql, setter, mapper);
        log.info("关键词召回 kbId={} terms={} required={} hits={}",
                request.getKbId().trim(), terms.size(), requiredMatches,
                hits == null ? 0 : hits.size());
        return hits == null ? List.of() : hits;
    }

    /** 生成 (CASE WHEN c.content ILIKE ? ESCAPE '\' THEN 1 ELSE 0 END + ...) 匹配表达式。 */
    private static String buildMatchExpression(int termCount) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < termCount; i++) {
            if (i > 0) {
                sb.append(" + ");
            }
            sb.append("(CASE WHEN c.content ILIKE ? ESCAPE '\\' THEN 1 ELSE 0 END)");
        }
        return sb.toString();
    }

    /** 生成可下推到索引扫描的 OR 预过滤表达式（requiredMatches >= 1，语义等价且不改变结果）。 */
    private static String buildAnyMatchExpression(int termCount) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < termCount; i++) {
            if (i > 0) {
                sb.append(" OR ");
            }
            sb.append("c.content ILIKE ? ESCAPE '\\'");
        }
        return sb.toString();
    }

    /** ResultSet 行转命中模型。 */
    private static RetrievalHit toHit(ResultSet rs, int rank, int termCount) throws SQLException {
        RetrievalHit hit = new RetrievalHit();
        hit.setText(rs.getString("content"));
        hit.setSummary(rs.getString("summary"));
        hit.setFilename(rs.getString("filename"));
        hit.setChunkId(rs.getString("id"));
        hit.setDocumentId(rs.getString("document_id"));
        hit.setKbId(rs.getString("kb_id"));
        hit.setKind(RetrievalHit.KIND_CHUNK);
        double keywordScore = termCount <= 0 ? 0 : (double) rs.getInt("matched_terms") / termCount;
        hit.setKeywordScore(keywordScore);
        hit.setScore(keywordScore);
        hit.setVectorScore(null);
        hit.setRetrievalSources(List.of("keyword"));
        hit.setRank(rank);
        return hit;
    }
}
