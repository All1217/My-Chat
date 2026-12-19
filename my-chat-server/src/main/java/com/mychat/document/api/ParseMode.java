package com.mychat.document.api;

/** 文档解析模式：基础纯文本 / 结构化 / 外部高保真（不可用时回退结构化）。 */
public enum ParseMode {
    BASIC("basic"),
    STRUCTURED("structured"),
    EXTERNAL("external");

    private final String code;

    ParseMode(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 解析配置文件中的 code；非法值抛参数异常。 */
    public static ParseMode fromCode(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase();
        for (ParseMode mode : values()) {
            if (mode.code.equals(normalized)) {
                return mode;
            }
        }
        throw new IllegalArgumentException("parseMode 仅支持 basic / structured / external");
    }
}
