package com.mychat.apps.papertrade.ledger.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mychat.apps.papertrade.ledger.entity.po.PaperOrder;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/** paper_order 表访问。 */
@Mapper
public interface PaperOrderMapper extends BaseMapper<PaperOrder> {

    /** 仅当订单仍为 PENDING 时写入成交终态。 */
    @Update("UPDATE paper_order SET status='FILLED', filled_qty=#{o.filledQty}, fill_price=#{o.fillPrice}, "
            + "fee=#{o.fee}, realized_pnl=#{o.realizedPnl}, trade_date=#{o.tradeDate}, reject_reason=NULL "
            + "WHERE id=#{o.id} AND status='PENDING'")
    int markFilled(@Param("o") PaperOrder order);

    /** 仅当订单仍为 PENDING 时写入拒绝终态。 */
    @Update("UPDATE paper_order SET status='REJECTED', reject_reason=#{reason}, filled_qty=NULL, "
            + "fill_price=NULL, trade_date=NULL WHERE id=#{id} AND status='PENDING'")
    int markRejected(@Param("id") String id, @Param("reason") String reason);

    /** 仅当订单仍为 PENDING 时取消。 */
    @Update("UPDATE paper_order SET status='CANCELLED', reject_reason=#{reason} "
            + "WHERE id=#{id} AND status='PENDING'")
    int markCancelled(@Param("id") String id, @Param("reason") String reason);
}
