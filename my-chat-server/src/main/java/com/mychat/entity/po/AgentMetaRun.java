package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 元认知主账：与 agent_run 一对一，记录停的结论、预算伸缩与降级。 */
@Data
@TableName("agent_meta_run")
public class AgentMetaRun {

    /** 与 agent_run.id 一致。 */
    @TableId(type = IdType.INPUT)
    private String id;
    private String scenario;
    private String profileVersion;
    private String metaMode;
    private String policyId;
    private Integer envelopeFloor;
    private Integer envelopeCeiling;
    private Integer envelopeUsed;
    private Integer budgetExtensions;
    private Integer metaCalls;
    private Integer reflectionRounds;
    private Integer reflectionVetoes;
    private Integer planVersion;
    private String stopReason;
    private BigDecimal stopScore;
    private BigDecimal confidenceRaw;
    private BigDecimal confidenceCalibrated;
    private Integer calibrationBucket;
    private Boolean metaDegraded;
    private Boolean manualReviewRequired;
    private Boolean delivered;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
