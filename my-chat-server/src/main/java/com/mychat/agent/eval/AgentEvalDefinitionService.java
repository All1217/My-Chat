package com.mychat.agent.eval;

import com.mychat.entity.po.AgentEvalDefinition;
import com.mychat.mapper.AgentEvalDefinitionMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 评估口径目录读取：代码目录为唯一事实源，DB 行补充状态/激活时间。 */
@Service
public class AgentEvalDefinitionService {

    private final AgentEvalDefinitionMapper mapper;

    /** 注入定义 Mapper。 */
    public AgentEvalDefinitionService(AgentEvalDefinitionMapper mapper) {
        this.mapper = mapper;
    }

    /** 当前启用定义（代码目录）；看板覆盖率只用启用定义。 */
    public List<EvalDefinitions.Spec> activeSpecs() {
        return EvalDefinitions.active();
    }

    /** 全量目录（含 P2 DRAFT），合并 DB 的状态与激活时间。 */
    public List<AgentEvalDefinitionVO> list() {
        Map<String, AgentEvalDefinition> rows = new LinkedHashMap<>();
        try {
            for (AgentEvalDefinition row : mapper.selectList(null)) {
                rows.put(row.getId(), row);
            }
        } catch (RuntimeException exception) {
            // DB 不可用时回退代码目录（只读目录仍可展示）
        }
        List<AgentEvalDefinitionVO> out = new ArrayList<>();
        for (EvalDefinitions.Spec spec : EvalDefinitions.all()) {
            out.add(AgentEvalDefinitionVO.of(spec, rows.get(spec.id())));
        }
        return out;
    }
}
