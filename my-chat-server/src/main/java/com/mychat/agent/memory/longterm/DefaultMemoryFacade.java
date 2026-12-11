package com.mychat.agent.memory.longterm;

import com.mychat.agent.memory.RunWorkingMemory;
import com.mychat.agent.memory.WorkingMemoryStore;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.session.SessionService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * {@link MemoryFacade} 默认实现：三类读取各自委派给数据源，本身不做缓存与拼装。
 * <ul>
 *   <li>对话视图 → {@link SessionService}（活动视图；会话不存在返回空）；</li>
 *   <li>运行记忆 → {@link WorkingMemoryStore}（空标识返回空记忆，不查库）；</li>
 *   <li>长期记忆 → {@link LongTermMemoryService}（三表聚合，默认取最近
 *       {@value #DEFAULT_RECENT_PERFORMANCE} 条表现）。</li>
 * </ul>
 * 空标识（blank）在门面层直接归一为空结果，避免把「参数没传」当成「无记录」写进日志或抛给调用方；
 * 真正非法参数（如写路径的 userKey）仍由 {@link LongTermMemoryService} 抛
 * {@link IllegalArgumentException}。
 */
@Service
public class DefaultMemoryFacade implements MemoryFacade {

    /** 长期记忆快照默认携带的最近表现条数。 */
    public static final int DEFAULT_RECENT_PERFORMANCE = 5;

    private final SessionService sessionService;
    private final WorkingMemoryStore workingMemoryStore;
    private final LongTermMemoryService longTermMemoryService;

    /** 注入三类记忆的数据源。 */
    public DefaultMemoryFacade(SessionService sessionService,
                               WorkingMemoryStore workingMemoryStore,
                               LongTermMemoryService longTermMemoryService) {
        this.sessionService = sessionService;
        this.workingMemoryStore = workingMemoryStore;
        this.longTermMemoryService = longTermMemoryService;
    }

    /** 读 Session Memory 活动视图；会话不存在或标识为空返回空列表。 */
    @Override
    public List<Message> dialogueView(String sessionId) {
        if (!StringUtils.hasText(sessionId)) {
            return List.of();
        }
        String id = sessionId.trim();
        if (sessionService.findById(id) == null) {
            return List.of();
        }
        List<Message> messages = sessionService.getActiveMessages(id);
        return messages == null ? List.of() : List.copyOf(messages);
    }

    /** 读运行工作记忆；标识为空或存储返回 null 时给空记忆。 */
    @Override
    public RunWorkingMemory runMemory(String runId) {
        if (!StringUtils.hasText(runId)) {
            return new RunWorkingMemory("");
        }
        String id = runId.trim();
        RunWorkingMemory memory = workingMemoryStore.load(id);
        return memory != null ? memory : new RunWorkingMemory(id);
    }

    /** 聚合三类长期记忆；标识为空或三份数据都为空时返回空快照。 */
    @Override
    public LongTermSnapshot longTerm(String userKey, String scenario) {
        if (!StringUtils.hasText(userKey) || !StringUtils.hasText(scenario)) {
            return LongTermSnapshot.empty();
        }
        String key = userKey.trim();
        String scene = scenario.trim();
        LongTermSnapshot snapshot = new LongTermSnapshot(
                longTermMemoryService.profile(key),
                longTermMemoryService.state(key, scene),
                longTermMemoryService.recentPerformance(key, scene, DEFAULT_RECENT_PERFORMANCE));
        return snapshot.isEmpty() ? LongTermSnapshot.empty() : snapshot;
    }

    /** 删除用户长期记忆，转调 {@link LongTermMemoryService#deleteUser(String)}。 */
    @Override
    public void deleteUser(String userKey) {
        longTermMemoryService.deleteUser(userKey);
    }
}
