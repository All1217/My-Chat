package com.mychat.service.knowledge.impl;

import com.mychat.entity.po.DocumentMeta;
import com.mychat.entity.po.KnowledgeBase;
import com.mychat.service.knowledge.api.RagContext;
import com.mychat.service.knowledge.api.RetrievalHit;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * RAG 上下文渲染：把检索结果拼成模型提示词与聊天引用，保持既有文案与截断规则。
 */
@Component
public class RagContextRenderer {

    /** 聊天引用摘录上限，控制 NDJSON 体积（对齐 Dify retriever_resources.content 截短）。 */
    public static final int CITATION_SNIPPET_MAX_CHARS = 200;

    /** 文档目录上下文：目录引用带 kind=catalog，无分数。 */
    public RagContext catalogContext(KnowledgeBase kb, List<DocumentMeta> docs, boolean overviewIntent) {
        return new RagContext(formatCatalog(kb, docs, overviewIntent), true, 0, catalogCitations(docs));
    }

    /** 向量命中上下文：命中片段带 chunk 引用，正文与摘要各截到上限。 */
    public RagContext chunkContext(List<RetrievalHit> hits) {
        return new RagContext(formatChunks(hits), false, hits.size(), chunkCitations(hits));
    }

    /** 拼文档目录；emptyHits 表示因 0 hit 而来，需提示换具体问题。 */
    public String formatCatalog(KnowledgeBase kb, List<DocumentMeta> docs, boolean overviewIntent) {
        StringBuilder sb = new StringBuilder();
        sb.append("【文档目录｜这是知识库内已就绪文档的清单，不是检索到的全部正文。");
        sb.append("禁止根据下列条目声称「知识库仅有 N 个章节」或把目录当成全文。】\n");
        if (kb != null && StringUtils.hasText(kb.getName())) {
            sb.append("知识库：").append(kb.getName()).append('\n');
        }
        if (kb != null && StringUtils.hasText(kb.getDescription())) {
            sb.append("描述：").append(kb.getDescription()).append('\n');
        }
        if (docs == null || docs.isEmpty()) {
            sb.append("（尚无已就绪文档）\n");
            return sb.toString();
        }
        int i = 1;
        for (DocumentMeta doc : docs) {
            int chunks = doc.getChunkCount() != null ? doc.getChunkCount() : 0;
            sb.append(i++).append(". ")
                    .append(doc.getFilename() != null ? doc.getFilename() : "未命名")
                    .append("（").append(chunks).append(" 个分片）\n");
        }
        if (overviewIntent) {
            sb.append("请根据上述文档清单概括库里有哪些资料，并请用户换一个具体问题（如某文档中的概念）。\n");
        } else {
            sb.append("当前问题未检索到足够相似的正文片段。请提示用户换更具体的问题（例如 Java 多态 / 操作系统）。\n");
        }
        return sb.toString();
    }

    /** 拼向量命中片段，并声明这不是全集。 */
    public String formatChunks(List<RetrievalHit> hits) {
        StringBuilder sb = new StringBuilder();
        sb.append("【检索片段｜以下只是相似度最高的若干片段，不是知识库的全部内容。禁止说「仅覆盖这些章节」。】\n");
        int i = 1;
        for (RetrievalHit hit : hits) {
            String filename = hit.getFilename();
            sb.append("---\n片段 ").append(i++).append('\n');
            if (StringUtils.hasText(filename)) {
                sb.append("来源：").append(filename).append('\n');
            }
            String summary = hit.getSummary();
            if (StringUtils.hasText(summary)) {
                sb.append("摘要：").append(summary).append('\n');
            }
            String body = hit.getText();
            sb.append(body != null ? body : "").append('\n');
        }
        return sb.toString();
    }

    /** 向量命中转聊天引用：截断正文与摘要，并标记 kind=chunk。 */
    public List<RetrievalHit> chunkCitations(List<RetrievalHit> hits) {
        if (hits == null || hits.isEmpty()) {
            return List.of();
        }
        List<RetrievalHit> list = new ArrayList<>(hits.size());
        for (RetrievalHit hit : hits) {
            list.add(forCitation(hit, RetrievalHit.KIND_CHUNK));
        }
        return list;
    }

    /** 就绪文档目录转聊天引用（无相似度分数，kind=catalog）。 */
    public List<RetrievalHit> catalogCitations(List<DocumentMeta> docs) {
        if (docs == null || docs.isEmpty()) {
            return List.of();
        }
        List<RetrievalHit> list = new ArrayList<>(docs.size());
        for (DocumentMeta doc : docs) {
            RetrievalHit hit = new RetrievalHit();
            hit.setFilename(doc.getFilename());
            hit.setDocumentId(doc.getId());
            hit.setKind(RetrievalHit.KIND_CATALOG);
            list.add(hit);
        }
        return list;
    }

    /** 复制命中并截短摘录，供 NDJSON args.citations 使用。 */
    public RetrievalHit forCitation(RetrievalHit hit, String kind) {
        RetrievalHit copy = new RetrievalHit();
        if (hit != null) {
            copy.setFilename(hit.getFilename());
            copy.setDocumentId(hit.getDocumentId());
            copy.setKbId(hit.getKbId());
            copy.setChunkId(hit.getChunkId());
            copy.setParentId(hit.getParentId());
            copy.setRank(hit.getRank());
            copy.setScore(hit.getScore());
            copy.setText(truncateSnippet(hit.getText()));
            copy.setSummary(truncateSnippet(hit.getSummary()));
        }
        copy.setKind(kind);
        return copy;
    }

    /** 截到 {@link #CITATION_SNIPPET_MAX_CHARS}；空串视为无摘录。 */
    public String truncateSnippet(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String t = raw.trim();
        if (t.length() <= CITATION_SNIPPET_MAX_CHARS) {
            return t;
        }
        return t.substring(0, CITATION_SNIPPET_MAX_CHARS);
    }
}
