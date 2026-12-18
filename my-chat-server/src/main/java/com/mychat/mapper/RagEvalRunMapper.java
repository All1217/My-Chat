package com.mychat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.entity.po.RagEvalRun;
import org.apache.ibatis.annotations.Mapper;

/**
 * RAG 评估运行表访问。
 */
@Mapper
public interface RagEvalRunMapper extends BaseMapper<RagEvalRun> {
}
