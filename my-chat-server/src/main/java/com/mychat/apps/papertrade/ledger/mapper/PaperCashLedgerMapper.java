package com.mychat.apps.papertrade.ledger.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.papertrade.ledger.entity.po.PaperCashLedger;
import org.apache.ibatis.annotations.Mapper;

/** 资金流水 Mapper。 */
@Mapper
public interface PaperCashLedgerMapper extends BaseMapper<PaperCashLedger> {
}
