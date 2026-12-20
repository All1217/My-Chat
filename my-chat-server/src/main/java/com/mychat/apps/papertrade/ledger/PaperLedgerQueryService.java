package com.mychat.apps.papertrade.ledger;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.ledger.entity.po.PaperCashLedger;
import com.mychat.apps.papertrade.ledger.entity.po.PaperTradeFill;
import com.mychat.apps.papertrade.ledger.entity.vo.PaperCashLedgerVO;
import com.mychat.apps.papertrade.ledger.entity.vo.PaperTradeFillVO;
import com.mychat.apps.papertrade.ledger.mapper.PaperCashLedgerMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperTradeFillMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** 成交流水与资金流水只读查询。 */
@Service
@RequiredArgsConstructor
public class PaperLedgerQueryService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PaperTradeFillMapper fillMapper;
    private final PaperCashLedgerMapper cashLedgerMapper;

    /** 最近成交记录。 */
    public List<PaperTradeFillVO> fills(int limit) {
        int n = clamp(limit);
        List<PaperTradeFill> rows = fillMapper.selectList(new LambdaQueryWrapper<PaperTradeFill>()
                .eq(PaperTradeFill::getAccountId, PaperAccount.DEFAULT_ID)
                .orderByDesc(PaperTradeFill::getCreatedAt)
                .last("LIMIT " + n));
        List<PaperTradeFillVO> out = new ArrayList<>();
        for (PaperTradeFill row : rows) {
            PaperTradeFillVO vo = new PaperTradeFillVO();
            vo.setId(row.getId());
            vo.setOrderId(row.getOrderId());
            vo.setSide(row.getSide());
            vo.setSymbol(row.getSymbol());
            vo.setMarket(row.getMarket());
            vo.setTradeDate(row.getTradeDate() == null ? null : row.getTradeDate().toString());
            vo.setQty(row.getQty());
            vo.setOpenPrice(row.getOpenPrice());
            vo.setFillPrice(row.getFillPrice());
            vo.setSlippageBps(row.getSlippageBps());
            vo.setCommission(row.getCommission());
            vo.setStampDuty(row.getStampDuty());
            vo.setTransferFee(row.getTransferFee());
            vo.setTotalFee(row.getTotalFee());
            vo.setRealizedPnl(row.getRealizedPnl());
            if (row.getCreatedAt() != null) {
                vo.setCreatedAt(row.getCreatedAt().format(TS));
            }
            out.add(vo);
        }
        return out;
    }

    /** 最近资金流水。 */
    public List<PaperCashLedgerVO> cashLedger(int limit) {
        int n = clamp(limit);
        List<PaperCashLedger> rows = cashLedgerMapper.selectList(new LambdaQueryWrapper<PaperCashLedger>()
                .eq(PaperCashLedger::getAccountId, PaperAccount.DEFAULT_ID)
                .orderByDesc(PaperCashLedger::getCreatedAt)
                .last("LIMIT " + n));
        List<PaperCashLedgerVO> out = new ArrayList<>();
        for (PaperCashLedger row : rows) {
            PaperCashLedgerVO vo = new PaperCashLedgerVO();
            vo.setId(row.getId());
            vo.setBizType(row.getBizType());
            vo.setAmount(row.getAmount());
            vo.setBalanceAfter(row.getBalanceAfter());
            vo.setRefType(row.getRefType());
            vo.setRefId(row.getRefId());
            vo.setSymbol(row.getSymbol());
            vo.setMemo(row.getMemo());
            if (row.getCreatedAt() != null) {
                vo.setCreatedAt(row.getCreatedAt().format(TS));
            }
            out.add(vo);
        }
        return out;
    }

    private static int clamp(int limit) {
        return Math.max(1, Math.min(200, limit));
    }
}
