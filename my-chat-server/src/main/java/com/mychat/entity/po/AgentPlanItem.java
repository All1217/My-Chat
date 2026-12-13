package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mychat.mapper.typehandler.JsonbListTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 可更新待办账本；plan_version 支持重规划后新旧版本对照。 */
@Data
@TableName(value = "agent_plan_item", autoResultMap = true)
public class AgentPlanItem {

    @TableId(type = IdType.INPUT)
    private String id;
    private String runId;
    private Integer planVersion;
    private Integer itemNo;
    private String title;
    private String acceptance;
    private String actionId;
    private Boolean noTool;
    private String status;
    private String verdict;
    private String verdictBy;
    @TableField(value = "evidence_ids", typeHandler = JsonbListTypeHandler.class)
    private List<Object> evidenceIds;
    private Integer supersededBy;
    private Integer updatedStep;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
