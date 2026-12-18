package com.mychat.service.knowledge.api.spi;

/**
 * 切分参数：目标 chunk token 数与相邻重叠 token 数。
 */
public record ChunkingOptions(int chunkSize, int chunkOverlap) {
}
