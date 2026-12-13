package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mychat.mapper.typehandler.JsonbListTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 交付前反思结论；decided_by 支持 RULE / MODEL / HUMAN 三态归因。 */
@Data
@TableName(value = "agent_reflection", autoResultMap = true)
public class AgentReflection {

    @TableId(type = IdType.INPUT)
    private String id;
    private String runId;
    private Integer planVersion;
    private Integer round;
    private String trigger;
    private String subjectKind;
    private String verdict;
    private String decidedBy;
    @TableField(value = "findings", typeHandler = JsonbListTypeHandler.class)
    private List<Object> findings;
    private Boolean vetoUsed;
    private Long elapsedMs;
    private LocalDateTime createdAt;
}
