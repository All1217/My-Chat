package com.mychat.agent.memory.longterm;

import com.mychat.agent.memory.RunWorkingMemory;
import org.springframework.ai.chat.messages.Message;

import java.util.List;

/**
 * 记忆统一读取入口：对上层只暴露三类视图，避免各调用方自己去拼 Session Memory、
 * 工作记忆与长期记忆。
 * <ul>
 *   <li>{@link #dialogueView(String)}：对话视图（Session Memory 活动视图）；</li>
 *   <li>{@link #runMemory(String)}：单次 Run 的运行工作记忆；</li>
 *   <li>{@link #longTerm(String, String)}：用户 + 场景维度的长期记忆聚合快照。</li>
 * </ul>
 * 三类视图都是只读投影：写入仍走各自的写入口（Session Memory 的 persist、工作记忆
 * {@code WorkingMemoryStore}、长期记忆 {@link LongTermMemoryService}）。
 * <p>
 * 读取失败策略：空标识或缺省（会话不存在、无长期记录）一律返回空结果，不抛异常；
 * 底层数据库异常直接向上传播，由调用方决定是否降级。
 */
public interface MemoryFacade {

    /**
     * 读会话的对话视图（Session Memory 活动视图）。
     *
     * @param sessionId 会话 ID（与 AI_SESSION.id 一致）
     * @return 活动消息；会话不存在或标识为空时返回空列表
     */
    List<Message> dialogueView(String sessionId);

    /**
     * 读一次 Run 的运行工作记忆。
     *
     * @param runId Run ID
     * @return 运行工作记忆；标识为空时返回空记忆（不会为 null）
     */
    RunWorkingMemory runMemory(String runId);

    /**
     * 读用户在某场景下的长期记忆快照。
     *
     * @param userKey  业务用户键
     * @param scenario 场景 ID
     * @return 快照；三份数据都没有时返回 {@link LongTermSnapshot#empty()}，不会为 null
     */
    LongTermSnapshot longTerm(String userKey, String scenario);

    /**
     * 遗忘某用户的全部长期记忆（三表删除），转调 {@link LongTermMemoryService#deleteUser(String)}。
     *
     * @param userKey 业务用户键
     */
    void deleteUser(String userKey);
}
