package com.mychat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.entity.po.RagEvalCaseResult;
import org.apache.ibatis.annotations.Mapper;

/**
 * RAG 评估单题结果表访问。
 */
@Mapper
public interface RagEvalCaseResultMapper extends BaseMapper<RagEvalCaseResult> {
}
