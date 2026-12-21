package com.mychat.agent.eval;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.entity.po.AgentEvalDefinition;
import com.mychat.mapper.AgentEvalDefinitionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 启动期把 {@link EvalDefinitions} 同步到 agent_eval_definition 表：
 * 缺的插入；代码已激活但库里为 DRAFT 的补激活并记录 activated_at（覆盖率分母起点）。
 */
@Component
public class AgentEvalDefinitionSeedRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentEvalDefinitionSeedRunner.class);

    private final AgentEvalDefinitionMapper mapper;

    /** 注入定义 Mapper。 */
    public AgentEvalDefinitionSeedRunner(AgentEvalDefinitionMapper mapper) {
        this.mapper = mapper;
    }

    /** 启动时同步定义目录；失败只告警，不阻断启动。 */
    @Override
    public void run(ApplicationArguments args) {
        try {
            seed();
        } catch (RuntimeException exception) {
            log.warn("同步评估定义失败（评估台账将回退代码目录）: {}", exception.getMessage());
        }
    }

    /** 幂等同步全部定义。 */
    public void seed() {
        LocalDateTime now = LocalDateTime.now();
        for (EvalDefinitions.Spec spec : EvalDefinitions.all()) {
            AgentEvalDefinition existing = mapper.selectById(spec.id());
            if (existing == null) {
                AgentEvalDefinition row = toRow(spec, now);
                mapper.insert(row);
                continue;
            }
            if (spec.active() && !"ACTIVE".equals(existing.getStatus())) {
                existing.setStatus("ACTIVE");
                existing.setActivatedAt(existing.getActivatedAt() == null
                        ? now : existing.getActivatedAt());
                mapper.updateById(existing);
            } else if (spec.active() && existing.getActivatedAt() == null) {
                existing.setActivatedAt(now);
                mapper.updateById(existing);
            }
        }
    }

    /** 代码定义转行。 */
    private AgentEvalDefinition toRow(EvalDefinitions.Spec spec, LocalDateTime now) {
        AgentEvalDefinition row = new AgentEvalDefinition();
        row.setId(spec.id());
        row.setFamily(spec.family());
        row.setDefinitionKey(spec.definitionKey());
        row.setVersion(spec.version());
        row.setScenarioScope(new ArrayList<>(spec.scenarioScope()));
        row.setMetricSchema(new ArrayList<>(spec.metricSchema()));
        row.setRubric(spec.rubric());
        row.setStatus(spec.active() ? "ACTIVE" : "DRAFT");
        row.setActivatedAt(spec.active() ? now : null);
        row.setCreatedAt(now);
        return row;
    }

    /** 读取当前 DB 中指定状态的定义（供测试/排障）。 */
    public List<AgentEvalDefinition> list(String status) {
        return mapper.selectList(new LambdaQueryWrapper<AgentEvalDefinition>()
                .eq(status != null && !status.isBlank(), AgentEvalDefinition::getStatus, status));
    }
}
