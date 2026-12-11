package com.mychat.agent.context;

import org.springframework.stereotype.Component;

import java.util.List;

/** 把分配后的上下文条目渲染成稳定的 prompt 文本。 */
@Component
public class ContextRenderer {

    /** 缺少来源时的占位符。 */
    private static final String UNKNOWN_SOURCE = "unknown";

    /**
     * 每项渲染为 {@code 【kind / source】\n内容\n\n}；ref 非空时在内容后追加引用行。
     */
    public String render(List<ContextItem> items) {
        if (items == null || items.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (ContextItem item : items) {
            if (item == null) {
                continue;
            }
            String source = item.source() == null || item.source().isBlank()
                    ? UNKNOWN_SOURCE : item.source();
            text.append("【").append(item.kind().name()).append(" / ").append(source).append("】\n")
                    .append(item.content() == null ? "" : item.content()).append('\n');
            if (item.ref() != null && !item.ref().isBlank()) {
                text.append("（引用：").append(item.ref()).append("）\n");
            }
            text.append('\n');
        }
        return text.toString();
    }
}
