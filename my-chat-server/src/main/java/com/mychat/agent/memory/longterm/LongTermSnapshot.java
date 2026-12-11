package com.mychat.agent.memory.longterm;

import com.mychat.entity.po.PerformanceHistory;
import com.mychat.entity.po.ScenarioState;
import com.mychat.entity.po.UserProfile;

import java.util.List;
import java.util.Optional;

/**
 * 长期记忆快照：用户画像 + 场景状态 + 最近表现，供上下文装配一次取齐。
 * <p>
 * 三份数据相互独立：任一缺失只表示该项没有记录，不代表快照不可用。所有字段不为 null，
 * 缺失用 {@link Optional#empty()} / 空列表表示。
 *
 * @param profile           用户画像（可能为空）
 * @param state             该场景的状态（可能为空）
 * @param recentPerformance 最近表现，按记录时间倒序（可能为空列表）
 */
public record LongTermSnapshot(Optional<UserProfile> profile,
                               Optional<ScenarioState> state,
                               List<PerformanceHistory> recentPerformance) {

    /** 归一一：null 归一为空 Optional / 空列表，列表做不可变拷贝。 */
    public LongTermSnapshot {
        profile = profile == null ? Optional.empty() : profile;
        state = state == null ? Optional.empty() : state;
        recentPerformance = recentPerformance == null ? List.of() : List.copyOf(recentPerformance);
    }

    /** 空快照：三项都没有记录。 */
    public static LongTermSnapshot empty() {
        return new LongTermSnapshot(Optional.empty(), Optional.empty(), List.of());
    }

    /** 是否没有任何长期记忆记录。 */
    public boolean isEmpty() {
        return profile.isEmpty() && state.isEmpty() && recentPerformance.isEmpty();
    }
}
