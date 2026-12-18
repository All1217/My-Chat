package com.mychat.service.knowledge.api;

import lombok.Data;

/**
 * 只读分段列表的单条：位置、原文、摘要（无检索分数）。
 */
@Data
public class DocumentChunkItemView {

    /** 切段 ID（与向量段 ID 一致），供评估标注期望命中 chunk。 */
    private String chunkId;

    /** 切段下标，从 0 起 */
    private int position;

    /** 切段原文 */
    private String content;

    /** chunk 摘要；旧文档或摘要失败可空 */
    private String summary;
}
