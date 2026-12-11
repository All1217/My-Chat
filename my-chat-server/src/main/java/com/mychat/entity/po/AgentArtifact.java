package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mychat.mapper.typehandler.JsonbMapTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

/** Agent 证据全文实体：动作步骤观察的完整正文，供 read_artifact / search_evidence 检索。 */
@Data
@TableName(value = "agent_artifact", autoResultMap = true)
public class AgentArtifact {

    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("run_id")
    private String runId;
    @TableField("step_index")
    private Integer stepIndex;
    private String kind;
    private String content;
    private Integer tokens;
    @TableField(value = "metadata", typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> metadata;
    @TableField("created_at")
    private LocalDateTime createdAt;
}
