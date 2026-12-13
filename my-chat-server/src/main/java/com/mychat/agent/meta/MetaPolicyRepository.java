package com.mychat.agent.meta;

import com.mychat.agent.api.AgentMetaPolicy;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.config.AgentMetaProperties;
import com.mychat.mapper.AgentMetaPolicyMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 按场景读取 ACTIVE 权重策略，带 TTL 缓存支撑热回退；任何失败都退回内置默认值。 */
@Component
public class MetaPolicyRepository {

    private static final Logger log = LoggerFactory.getLogger(MetaPolicyRepository.class);

    private final AgentMetaPolicyMapper mapper;
    private final AgentMetaProperties properties;
    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    /** 注入 Mapper 与 TTL 配置。 */
    public MetaPolicyRepository(AgentMetaPolicyMapper mapper, AgentMetaProperties properties) {
        this.mapper = mapper;
        this.properties = properties;
    }

    /**
     * 取场景生效的评分策略。
     * <p>
     * 优先级：DB ACTIVE 行 &gt; 内置默认；STRICT 档再抬高门槛。
     */
    public StopScorePolicy policyFor(AgentScenarioProfile profile) {
        String scenario = profile.scenarioId().name();
        long now = System.currentTimeMillis();
        Entry cached = cache.get(scenario);
        if (cached != null && cached.expiresAt() > now) {
            return strict(cached.policy(), profile);
        }
        StopScorePolicy loaded = load(scenario);
        long ttl = Math.max(1L, properties.getPolicyCacheTtlSeconds()) * 1000L;
        cache.put(scenario, new Entry(loaded, now + ttl));
        return strict(loaded, profile);
    }

    /** 立即失效某场景缓存；人工改库后调它即可热生效。 */
    public void evict(String scenario) {
        if (scenario == null || scenario.isBlank()) {
            cache.clear();
        } else {
            cache.remove(scenario);
        }
    }

    /** 读库；失败或无 ACTIVE 行时返回默认策略。 */
    private StopScorePolicy load(String scenario) {
        try {
            com.mychat.entity.po.AgentMetaPolicy row = mapper.findActive(scenario);
            if (row == null) {
                return StopScorePolicy.defaults();
            }
            return StopScorePolicy.from(row.getWeights(), row.getThresholds(),
                    scenario + "-v" + row.getVersion());
        } catch (RuntimeException exception) {
            log.warn("读取元认知策略失败 scenario={}: {}", scenario, exception.getMessage());
            return StopScorePolicy.defaults();
        }
    }

    /** STRICT 档抬高交付门槛。 */
    private static StopScorePolicy strict(StopScorePolicy policy, AgentScenarioProfile profile) {
        AgentMetaPolicy meta = profile.meta();
        return meta == null ? policy : policy.strict(meta.calibrationProfile());
    }

    /** 缓存项。 */
    private record Entry(StopScorePolicy policy, long expiresAt) {
    }
}
