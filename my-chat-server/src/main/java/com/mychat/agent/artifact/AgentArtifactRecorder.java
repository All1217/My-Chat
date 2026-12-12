package com.mychat.agent.artifact;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.runtime.AgentRunListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 步骤观察入库：每个动作步骤的完整 observation 存进 evidence 库，
 * 让后续 read_artifact / search_evidence 能拿到全文而不是被截断的摘要。
 * 挂在 AgentLoop 的 Listener 列表上（@Component 由 Spring 收集）。
 */
@Component
@Order(110)
public class AgentArtifactRecorder implements AgentRunListener {

    private static final Logger log = LoggerFactory.getLogger(AgentArtifactRecorder.class);

    /** 只读元动作：其观察是检索/回读结果本身，入库会被再次检索到，形成「自我命中」噪声。 */
    private static final java.util.Set<String> META_ACTIONS =
            java.util.Set.of("search_evidence", "recall", "read_artifact");

    private final ArtifactStore store;

    /** 注入证据存储。 */
    public AgentArtifactRecorder(ArtifactStore store) {
        this.store = store;
    }

    /** Step 完成：把观察全文入库；任何异常都不得影响 Run。 */
    @Override
    public void onStepCompleted(AgentRunRequest request, AgentStepResult result) {
        if (request == null || request.context() == null || result == null) {
            return;
        }
        String content = result.observation();
        if (content == null || content.isBlank()) {
            return;
        }
        if (result.actionId() != null && META_ACTIONS.contains(result.actionId())) {
            return;
        }
        try {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("actionId", result.actionId());
            metadata.put("status", result.status() == null ? "" : result.status().name());
            store.save(request.context().runId(), result.index(), result.actionId(),
                    content, metadata);
        } catch (RuntimeException exception) {
            log.warn("记录步骤证据失败: {}", exception.getMessage());
        }
    }
}
