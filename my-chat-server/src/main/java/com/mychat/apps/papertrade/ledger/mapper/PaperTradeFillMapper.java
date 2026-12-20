package com.mychat.apps.papertrade.ledger.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.papertrade.ledger.entity.po.PaperTradeFill;
import org.apache.ibatis.annotations.Mapper;

/** 成交流水 Mapper。 */
@Mapper
public interface PaperTradeFillMapper extends BaseMapper<PaperTradeFill> {
}
