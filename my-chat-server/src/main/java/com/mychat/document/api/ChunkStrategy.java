package com.mychat.document.api;

/** 切分策略：Token 窗口或结构感知。 */
public enum ChunkStrategy {
    TOKEN("token"),
    STRUCTURE("structure");

    private final String code;

    ChunkStrategy(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 解析切分策略 code；非法值抛参数异常。 */
    public static ChunkStrategy fromCode(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase();
        for (ChunkStrategy strategy : values()) {
            if (strategy.code.equals(normalized)) {
                return strategy;
            }
        }
        throw new IllegalArgumentException("chunkStrategy 仅支持 token / structure");
    }
}
