package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mychat.mapper.typehandler.JsonbListTypeHandler;
import com.mychat.mapper.typehandler.JsonbMapTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Agent 评估口径定义（版本化）。 */
@Data
@TableName(value = "agent_eval_definition", autoResultMap = true)
public class AgentEvalDefinition {

    @TableId(type = IdType.INPUT)
    private String id;
    private String family;
    @TableField("definition_key")
    private String definitionKey;
    private String version;
    @TableField(value = "scenario_scope", typeHandler = JsonbListTypeHandler.class)
    private List<Object> scenarioScope;
    @TableField(value = "metric_schema", typeHandler = JsonbListTypeHandler.class)
    private List<Object> metricSchema;
    @TableField(value = "rubric", typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> rubric;
    private String status;
    @TableField("activated_at")
    private LocalDateTime activatedAt;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
