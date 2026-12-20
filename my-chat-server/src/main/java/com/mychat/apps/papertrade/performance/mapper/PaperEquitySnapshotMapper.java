package com.mychat.apps.papertrade.performance.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.papertrade.performance.entity.po.PaperEquitySnapshot;
import org.apache.ibatis.annotations.Mapper;

/** 净值快照 Mapper。 */
@Mapper
public interface PaperEquitySnapshotMapper extends BaseMapper<PaperEquitySnapshot> {
}
