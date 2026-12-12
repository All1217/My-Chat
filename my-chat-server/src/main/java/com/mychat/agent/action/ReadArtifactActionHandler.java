package com.mychat.agent.action;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.artifact.ArtifactStore;
import com.mychat.agent.runtime.AgentActionHandler;
import com.mychat.agent.runtime.AgentDecision;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 只读证据读取动作：按证据 id 读取全文，支持字符 offset/limit 分页。 */
@Component
public class ReadArtifactActionHandler implements AgentActionHandler {

    private final ArtifactStore store;

    /** 注入证据存储。 */
    public ReadArtifactActionHandler(ArtifactStore store) {
        this.store = store;
    }

    /** 动作声明：只读、无额外工具组。 */
    @Override
    public AgentAction action() {
        return new AgentAction(
                "read_artifact",
                "按 id 读取证据全文，支持字符分页",
                "{\"id\":\"...\",\"offset\":0,\"limit\":8000}",
                "artifact",
                AgentAction.SideEffectLevel.READ_ONLY);
    }

    private static final java.util.regex.Pattern HANDLE =
            java.util.regex.Pattern.compile("art:s(\\d+)(?:#[^\\s，。；;]*)?");

    /**
     * 从 parameters 取 id/offset/limit，返回「header + 空行 + 正文」。
     * id 支持证据 id 或工作集句柄 art:sN；未命中或 offset 越界时返回失败观察。
     */
    @Override
    public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
        String id = text(decision.parameters().get("id"));
        if (id.isBlank()) {
            return failure(stepIndex, id, "缺少证据 id（参数 id，示例 {\"id\":\"<32位id>\"} 或 art:s3）");
        }
        java.util.regex.Matcher matcher = HANDLE.matcher(id);
        if (matcher.find()) {
            int sourceStep = Integer.parseInt(matcher.group(1));
            String resolved = store.findIdByRunStep(request.context().runId(), sourceStep);
            if (resolved == null || resolved.isBlank()) {
                return failure(stepIndex, id, "未找到 " + matcher.group()
                        + " 对应的证据；该步骤没有入库证据，换 id 或先执行产生证据的动作");
            }
            id = resolved;
        }
        int offset = nonNegativeInt(decision.parameters().get("offset"), 0);
        int limit = nonNegativeInt(decision.parameters().get("limit"),
                ArtifactStore.DEFAULT_LIMIT_CHARS);
        ArtifactStore.Slice slice = store.read(id, offset, limit);
        Map<String, Object> metadata = metadata(id, slice);
        if (!slice.found()) {
            return new AgentStepResult(stepIndex, action().id(),
                    AgentStepResult.Status.FAILED, slice.header(), slice.header(), metadata);
        }
        String observation = slice.header() + "\n\n" + slice.content();
        return new AgentStepResult(stepIndex, action().id(),
                AgentStepResult.Status.SUCCEEDED, observation, null, metadata);
    }

    /** 构造失败观察。 */
    private AgentStepResult failure(int stepIndex, String id, String message) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("artifactId", id);
        metadata.put("artifactFound", false);
        return new AgentStepResult(stepIndex, action().id(), AgentStepResult.Status.FAILED,
                message, message, metadata);
    }

    /** 构造读取元数据，便于 Trace/排障定位证据与分页区间。 */
    private static Map<String, Object> metadata(String id, ArtifactStore.Slice slice) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("artifactId", id);
        metadata.put("artifactFound", slice.found());
        metadata.put("artifactOffset", slice.offset());
        metadata.put("artifactEnd", slice.end());
        metadata.put("artifactTotal", slice.total());
        return metadata;
    }

    /** 解析非负整数参数；缺失/非法按默认值。 */
    private static int nonNegativeInt(Object raw, int fallback) {
        if (raw == null) {
            return fallback;
        }
        try {
            return Math.max(0, Integer.parseInt(String.valueOf(raw).trim()));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /** 安全转文本。 */
    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
