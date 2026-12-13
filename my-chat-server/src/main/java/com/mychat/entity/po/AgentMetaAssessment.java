package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mychat.mapper.typehandler.JsonbListTypeHandler;
import com.mychat.mapper.typehandler.JsonbMapTypeHandler;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 元认知评分快照：确定性特征 + 模型离散自评的融合结果。 */
@Data
@TableName(value = "agent_meta_assessment", autoResultMap = true)
public class AgentMetaAssessment {

    @TableId(type = IdType.INPUT)
    private String id;
    private String runId;
    private Integer stepIndex;
    private String source;
    private String mode;
    private BigDecimal stopScore;
    private BigDecimal confidence;
    private BigDecimal evidenceCoverage;
    private BigDecimal planCompletion;
    @TableField(value = "features", typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> features;
    @TableField(value = "blocking_gaps", typeHandler = JsonbListTypeHandler.class)
    private List<Object> blockingGaps;
    private String modelName;
    private Integer promptTokens;
    private Integer completionTokens;
    private Long elapsedMs;
    private LocalDateTime createdAt;
}
