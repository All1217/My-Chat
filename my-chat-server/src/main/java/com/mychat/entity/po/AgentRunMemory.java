package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mychat.mapper.typehandler.JsonbMapTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

/** Agent Run 运行工作记忆；text 是给 Planner 的短文本，完整正文仍在 agent_run_step。 */
@Data
@TableName(value = "agent_run_memory", autoResultMap = true)
public class AgentRunMemory {

    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("run_id")
    private String runId;
    private String kind;
    @TableField("mem_key")
    private String memKey;
    @TableField("step_index")
    private Integer stepIndex;
    private String status;
    private String text;
    @TableField(value = "detail", typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> detail;
    @TableField("original_chars")
    private Integer originalChars;
    @TableField("created_at")
    private LocalDateTime createdAt;
    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
