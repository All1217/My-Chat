package com.mychat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.entity.po.RagEvalCase;
import org.apache.ibatis.annotations.Mapper;

/**
 * RAG 评估用例表访问。
 */
@Mapper
public interface RagEvalCaseMapper extends BaseMapper<RagEvalCase> {
}
