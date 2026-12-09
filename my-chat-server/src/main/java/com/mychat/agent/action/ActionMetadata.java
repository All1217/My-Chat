package com.mychat.agent.action;

import java.util.LinkedHashMap;
import java.util.Map;

/** 动作元数据小工具：在不丢失 usage 的前提下追加稳定记忆键。 */
public final class ActionMetadata {

    /** 工具类不实例化。 */
    private ActionMetadata() {
    }

    /** 复制元数据并写入 memoryKey。 */
    public static Map<String, Object> withMemoryKey(Map<String, Object> source, String memoryKey) {
        Map<String, Object> metadata = new LinkedHashMap<>(
                source == null ? Map.of() : source);
        if (memoryKey != null && !memoryKey.isBlank()) {
            metadata.put("memoryKey", memoryKey);
        }
        return metadata;
    }
}
