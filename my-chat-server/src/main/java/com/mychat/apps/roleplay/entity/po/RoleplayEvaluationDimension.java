package com.mychat.apps.roleplay.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mychat.apps.roleplay.mapper.typehandler.JsonbStringTypeHandler;
import lombok.Data;

/** 角色扮演评估维度行。 */
@TableName("roleplay_evaluation_dimension")
@Data
public class RoleplayEvaluationDimension {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("evaluation_id")
    private String evaluationId;

    @TableField("dimension_key")
    private String dimensionKey;

    @TableField("score")
    private Integer score;

    @TableField("comment")
    private String comment;

    @TableField(value = "evidence", typeHandler = JsonbStringTypeHandler.class)
    private String evidence;

    @TableField("verified")
    private Boolean verified;
}
