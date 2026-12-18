package com.mychat.service.knowledge.api;

/**
 * 知识库异步任务类型常量。
 */
public final class KnowledgeJobs {

    public static final String KB_INGEST = "kb_ingest";

    /** RAG 检索评估运行任务。 */
    public static final String RAG_EVAL_RUN = "rag_eval_run";

    private KnowledgeJobs() {
    }
}
