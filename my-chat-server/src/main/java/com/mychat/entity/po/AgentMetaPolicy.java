package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mychat.mapper.typehandler.JsonbMapTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

/** 版本化停止评分权重与阈值；只有 ACTIVE 生效。 */
@Data
@TableName(value = "agent_meta_policy", autoResultMap = true)
public class AgentMetaPolicy {

    @TableId(type = IdType.INPUT)
    private String id;
    private String scenario;
    private Integer version;
    private String status;
    @TableField(value = "weights", typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> weights;
    @TableField(value = "thresholds", typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> thresholds;
    @TableField(value = "calibration", typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> calibration;
    private String promotedBy;
    private LocalDateTime promotedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
