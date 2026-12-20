package com.mychat.apps.papertrade.ledger;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.apps.market.EtfPremiumClient;
import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.MarketSymbolParser;
import com.mychat.apps.market.ResolvedSymbol;
import com.mychat.apps.market.entity.vo.KlinePointVO;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import com.mychat.apps.papertrade.PaperTradeProperties;
import com.mychat.apps.papertrade.corporate.PaperCorporateActionService;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.ledger.entity.po.PaperCashLedger;
import com.mychat.apps.papertrade.ledger.entity.po.PaperOrder;
import com.mychat.apps.papertrade.ledger.entity.po.PaperPosition;
import com.mychat.apps.papertrade.ledger.entity.po.PaperTradeFill;
import com.mychat.apps.papertrade.ledger.entity.vo.SettlementStatsVO;
import com.mychat.apps.papertrade.ledger.mapper.PaperAccountMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperCashLedgerMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperOrderMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperPositionMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperTradeFillMapper;
import com.mychat.apps.papertrade.research.PaperResearchService;
import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import com.mychat.apps.papertrade.trader.mapper.PaperAiDecisionMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 挂单结算：按目标交易日日 K 开盘价成交，写成交/现金流水、持仓与决策状态。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaperOrderSettlementService {

    private static final ZoneId CN_ZONE = ZoneId.of("Asia/Shanghai");

    private final PaperTradeService tradeService;
    private final PaperOrderMapper orderMapper;
    private final PaperTradeFillMapper fillMapper;
    private final PaperCashLedgerMapper cashLedgerMapper;
    private final PaperPositionMapper positionMapper;
    private final PaperAccountMapper accountMapper;
    private final MarketQuoteClient quoteClient;
    private final PaperTradeProperties properties;
    private final PaperFeeCalculator feeCalculator;
    private final PaperAiDecisionMapper decisionMapper;
    private final PaperResearchService researchService;
    private final PaperCorporateActionService corporateActionService;

    /** 扫描全部 PENDING 订单并按账户 FIFO 结算。 */
    @Transactional
    public SettlementStatsVO settleDue() {
        // 1. 先锁账户，再读取待结算订单，避免与取消/重置并发时使用过期快照
        PaperAccount account = tradeService.requireAccountForUpdate();
        List<PaperOrder> pending = orderMapper.selectList(new LambdaQueryWrapper<PaperOrder>()
                .eq(PaperOrder::getStatus, PaperOrder.STATUS_PENDING)
                .eq(PaperOrder::getAccountId, account.getId())
                .orderByAsc(PaperOrder::getCreatedAt)
                .orderByAsc(PaperOrder::getId));
        if (pending.isEmpty()) {
            // 没有挂单也要应用到期公司行为（分红/送转/拆股/配股）
            int events = corporateActionService.applyDueForAccount(account, LocalDate.now(CN_ZONE));
            return new SettlementStatsVO(0, 0, 0, 0, events);
        }
        int processed = 0;
        int filled = 0;
        int rejected = 0;
        int stillPending = 0;
        for (PaperOrder order : pending) {
            processed++;
            Outcome outcome = settleOne(account, order);
            if (outcome == Outcome.FILLED) {
                filled++;
            } else if (outcome == Outcome.REJECTED) {
                rejected++;
            } else {
                stillPending++;
            }
        }
        // 2. 处理剩余到期公司行为（含没有订单的持仓）
        int eventsApplied = corporateActionService.applyDueForAccount(account, LocalDate.now(CN_ZONE));
        return new SettlementStatsVO(processed, filled, rejected, stillPending, eventsApplied);
    }

    /** 结算单笔订单；未到目标日返回 PENDING。 */
    private Outcome settleOne(PaperAccount account, PaperOrder order) {
        if (!PaperOrder.STATUS_PENDING.equals(order.getStatus())) {
            return Outcome.PENDING;
        }
        ResolvedSymbol resolved = MarketSymbolParser.parse(order.getSymbol());
        LocalDate marketToday = LocalDate.now(CN_ZONE);
        String range = rangeFor(order.getEarliestTradeDate(), marketToday);
        MarketQuoteVO quote;
        try {
            quote = quoteClient.fetchFresh(resolved.symbol(), range);
        } catch (Exception e) {
            log.warn("结算行情失败，订单保持 PENDING order={}: {}", order.getId(), e.getMessage());
            return Outcome.PENDING;
        }
        TargetBar target = findTargetBar(quote, order.getEarliestTradeDate());
        if (target == null) {
            return Outcome.PENDING;
        }
        LocalDate tradeDate = target.date();
        KlinePointVO bar = target.bar();
        // 当日 K 线未收盘前视为未完成，避免用形成中的高点/成交量
        if (!isBarFinal(resolved, tradeDate)) {
            return Outcome.PENDING;
        }
        // 除权日 <= 成交日的公司行为先于开盘结算应用
        corporateActionService.applyDueForAccount(account, tradeDate);
        if (!validBar(bar)) {
            return reject(account, order, "QUOTE_UNAVAILABLE：目标交易日行情无效");
        }
        if (bar.getVolume() == 0) {
            return reject(account, order, "SUSPENDED：目标交易日停牌或无成交");
        }
        BigDecimal open = BigDecimal.valueOf(bar.getOpen());
        BigDecimal high = BigDecimal.valueOf(bar.getHigh());
        BigDecimal low = BigDecimal.valueOf(bar.getLow());
        BigDecimal fillPrice = PaperTradePricing.executionPrice(open, high, low, order.getSide(),
                properties.getSlippageBps(), properties.getSpreadBps());
        if (fillPrice == null) {
            return reject(account, order, "QUOTE_UNAVAILABLE：无法计算成交价");
        }
        String collar = priceCollarReject(order, fillPrice);
        if (collar != null) {
            return reject(account, order, collar);
        }
        long tradable = PaperTradePricing.tradableShares(bar, quote.getVolumeMultiplier());
        int fillQty = PaperTradePricing.maxFillQty(tradable, properties.getMaxVolumeParticipationPct(),
                order.getQty(), order.getSide(), resolved.cn());
        if (fillQty <= 0) {
            return reject(account, order, "VOLUME_LIMIT：成交量占比限制下可成交不足一手");
        }
        BigDecimal notional = fillPrice.multiply(BigDecimal.valueOf(fillQty)).setScale(4, RoundingMode.HALF_UP);
        boolean etf = EtfPremiumClient.looksLikeEtf(order.getSymbol(), null);
        PaperFeeCalculator.FeeBreakdown fee = feeCalculator.calculate(order.getSide(), resolved, notional, etf);
        PaperPosition pos = positionMapper.selectByAccountAndSymbolForUpdate(account.getId(), order.getSymbol());
        BigDecimal startCash = account.getCash() == null ? BigDecimal.ZERO : account.getCash();
        BigDecimal realized = null;
        boolean fullExit = false;
        if (PaperOrder.SIDE_BUY.equals(order.getSide())) {
            if (tradeService.isInCooldown(account.getId(), order.getSymbol(), tradeDate)) {
                return reject(account, order, "IN_COOLDOWN：标的仍在冷却期");
            }
            BigDecimal need = notional.add(fee.total());
            if (startCash.compareTo(need) < 0) {
                return reject(account, order, "INSUFFICIENT_CASH：现金不足，需要 " + need + "，可用 " + startCash);
            }
        } else {
            if (pos == null) {
                return reject(account, order, "NO_POSITION：无持仓可卖");
            }
            int available = PaperTradeService.availableQty(pos, tradeDate);
            if (available < fillQty) {
                return reject(account, order, "T1_LOCKED：可卖不足（T+1），可卖 " + available + "，卖出 " + fillQty);
            }
            fullExit = pos.getQty() != null && pos.getQty() <= fillQty;
            BigDecimal avgCost = pos.getAvgCost() == null ? BigDecimal.ZERO : pos.getAvgCost();
            realized = fillPrice.subtract(avgCost).multiply(BigDecimal.valueOf(fillQty))
                    .subtract(fee.total()).setScale(4, RoundingMode.HALF_UP);
        }
        // 3. 先做 PENDING→FILLED 条件终态迁移，再产生任何账本副作用
        order.setFilledQty(fillQty);
        order.setFillPrice(fillPrice);
        order.setFee(fee.total());
        order.setRealizedPnl(realized);
        order.setTradeDate(tradeDate);
        order.setRejectReason(null);
        if (orderMapper.markFilled(order) == 0) {
            return Outcome.PENDING;
        }
        order.setStatus(PaperOrder.STATUS_FILLED);
        // 4. 写持仓、成交与现金流水
        if (PaperOrder.SIDE_BUY.equals(order.getSide())) {
            tradeService.applyBuy(account, resolved, pos, fillQty, fillPrice, notional, fee.total(), tradeDate);
        } else {
            tradeService.applySell(account, pos, fillQty, notional, fee.total(), tradeDate);
            tradeService.updateLossStreak(account, exitReasonOf(order), tradeDate);
        }
        writeFill(order, tradeDate, target, fillQty, fillPrice, fee, realized);
        writeCashLedger(account.getId(), order, startCash, notional, fee, tradeDate);
        updateDecision(order, true);
        if (PaperOrder.SIDE_BUY.equals(order.getSide())) {
            researchService.applyFillValueTier(order.getSymbol(), "BUY");
        } else if (fullExit) {
            researchService.applyFillValueTier(order.getSymbol(), "SELL");
        }
        log.info("挂单成交 {} {} x{} @{} fee={} tradeDate={}",
                order.getSide(), order.getSymbol(), fillQty, fillPrice, fee.total(), tradeDate);
        return Outcome.FILLED;
    }

    /** 写拒绝订单并回写决策。 */
    private Outcome reject(PaperAccount account, PaperOrder order, String reason) {
        if (orderMapper.markRejected(order.getId(), reason) == 0) {
            return Outcome.PENDING;
        }
        order.setStatus(PaperOrder.STATUS_REJECTED);
        order.setRejectReason(reason);
        order.setFilledQty(null);
        order.setFillPrice(null);
        order.setTradeDate(null);
        updateDecision(order, false);
        log.info("挂单拒绝 {} {} reason={}", order.getSide(), order.getSymbol(), reason);
        return Outcome.REJECTED;
    }

    /** 写成交记录。 */
    private void writeFill(PaperOrder order, LocalDate tradeDate, TargetBar target, int fillQty,
                           BigDecimal fillPrice, PaperFeeCalculator.FeeBreakdown fee, BigDecimal realized) {
        PaperTradeFill fill = new PaperTradeFill();
        fill.setId(UUID.randomUUID().toString().replace("-", ""));
        fill.setOrderId(order.getId());
        fill.setAccountId(order.getAccountId());
        fill.setSide(order.getSide());
        fill.setSymbol(order.getSymbol());
        fill.setMarket(order.getMarket());
        fill.setTradeDate(tradeDate);
        fill.setQty(fillQty);
        fill.setOpenPrice(BigDecimal.valueOf(target.bar().getOpen()).setScale(4, RoundingMode.HALF_UP));
        fill.setFillPrice(fillPrice);
        fill.setSlippageBps(BigDecimal.valueOf(properties.getSlippageBps() + properties.getSpreadBps() / 2.0)
                .setScale(2, RoundingMode.HALF_UP));
        fill.setCommission(fee.commission());
        fill.setStampDuty(fee.stampDuty());
        fill.setTransferFee(fee.transferFee());
        fill.setTotalFee(fee.total());
        fill.setRealizedPnl(realized);
        fillMapper.insert(fill);
    }

    /** 按买卖与费用拆分逐笔写资金流水，余额快照从结算前现金推进。 */
    private void writeCashLedger(String accountId, PaperOrder order, BigDecimal startCash,
                                 BigDecimal notional, PaperFeeCalculator.FeeBreakdown fee, LocalDate tradeDate) {
        BigDecimal balance = startCash;
        if (PaperOrder.SIDE_BUY.equals(order.getSide())) {
            balance = cashLedger(accountId, "TRADE_BUY", notional.negate(), balance, order, "买入成交额");
            balance = cashLedger(accountId, "COMMISSION", fee.commission().negate(), balance, order, "买入佣金");
            balance = cashLedger(accountId, "STAMP_DUTY", fee.stampDuty().negate(), balance, order, "印花税");
            balance = cashLedger(accountId, "TRANSFER_FEE", fee.transferFee().negate(), balance, order, "过户费");
        } else {
            balance = cashLedger(accountId, "TRADE_SELL", notional, balance, order, "卖出成交额");
            balance = cashLedger(accountId, "COMMISSION", fee.commission().negate(), balance, order, "卖出佣金");
            balance = cashLedger(accountId, "STAMP_DUTY", fee.stampDuty().negate(), balance, order, "印花税");
            balance = cashLedger(accountId, "TRANSFER_FEE", fee.transferFee().negate(), balance, order, "过户费");
        }
    }

    /** 写一条非零资金流水并返回新余额。 */
    private BigDecimal cashLedger(String accountId, String bizType, BigDecimal amount,
                                  BigDecimal balance, PaperOrder order, String memo) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) == 0) {
            return balance;
        }
        BigDecimal next = balance.add(amount).setScale(4, RoundingMode.HALF_UP);
        PaperCashLedger row = new PaperCashLedger();
        row.setId(UUID.randomUUID().toString().replace("-", ""));
        row.setAccountId(accountId);
        row.setBizType(bizType);
        row.setAmount(amount.setScale(4, RoundingMode.HALF_UP));
        row.setBalanceAfter(next);
        row.setRefType("ORDER");
        row.setRefId(order.getId());
        row.setSymbol(order.getSymbol());
        row.setMemo(memo);
        cashLedgerMapper.insert(row);
        return next;
    }

    /** 同步 AI 决策结果。 */
    private void updateDecision(PaperOrder order, boolean filled) {
        if (!StringUtils.hasText(order.getDecisionId())) {
            return;
        }
        PaperAiDecision decision = decisionMapper.selectByIdForUpdate(order.getDecisionId());
        if (decision == null) {
            return;
        }
        if (PaperAiDecision.EXEC_ORDERED.equals(decision.getExecStatus())
                || PaperAiDecision.EXEC_PENDING.equals(decision.getExecStatus())) {
            decision.setExecStatus(filled ? PaperAiDecision.EXEC_EXECUTED : PaperAiDecision.EXEC_REJECTED);
            if (!filled) {
                decision.setSkipReason(order.getRejectReason());
            } else {
                decision.setSkipReason(null);
            }
            decisionMapper.updateById(decision);
        }
    }

    private String priceCollarReject(PaperOrder order, BigDecimal fillPrice) {
        if (!PaperOrder.SOURCE_AI.equals(order.getSource()) || order.getReferencePrice() == null
                || order.getReferencePrice().compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        BigDecimal ref = order.getReferencePrice();
        BigDecimal diffPct = fillPrice.subtract(ref).abs().divide(ref, 6, RoundingMode.HALF_UP);
        double max = properties.getPriceCollarPct() <= 0 ? 0.02 : properties.getPriceCollarPct();
        if (diffPct.doubleValue() > max) {
            return "PRICE_COLLAR：参考价 " + ref + "，执行价 " + fillPrice
                    + "，偏离 " + diffPct.multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP)
                    + "% 超过 " + BigDecimal.valueOf(max * 100).setScale(2, RoundingMode.HALF_UP) + "%";
        }
        return null;
    }

    private static String exitReasonOf(PaperOrder order) {
        if (StringUtils.hasText(order.getExitReason())) {
            return order.getExitReason();
        }
        return PaperOrder.EXIT_MANUAL;
    }

    /** 目标日越早取数窗口越大，避免超过 1M 后误用窗口内最旧日 K。 */
    static String rangeFor(LocalDate earliest, LocalDate today) {
        if (earliest == null || !earliest.isBefore(today.minusMonths(1))) {
            return "1M";
        }
        if (!earliest.isBefore(today.minusMonths(6))) {
            return "6M";
        }
        return "1Y";
    }

    /** 只有目标交易日已收盘（A 股 15:05 / 美股 16:05）才视为最终日 K。 */
    static boolean isBarFinal(ResolvedSymbol resolved, LocalDate tradeDate) {
        ZoneId zone = resolved.cn() ? CN_ZONE : ZoneId.of("America/New_York");
        var local = LocalDateTime.now(CN_ZONE).atZone(CN_ZONE).withZoneSameInstant(zone);
        LocalDate today = local.toLocalDate();
        if (tradeDate.isBefore(today)) {
            return true;
        }
        if (tradeDate.isAfter(today)) {
            return false;
        }
        var ready = resolved.cn() ? java.time.LocalTime.of(15, 5) : java.time.LocalTime.of(16, 5);
        return !local.toLocalTime().isBefore(ready);
    }

    /** 日 K 数值合法性：价格为正、最高不低于最低、成交量非负。 */
    private static boolean validBar(KlinePointVO bar) {
        Double open = bar.getOpen();
        Double high = bar.getHigh();
        Double low = bar.getLow();
        Long volume = bar.getVolume();
        if (open == null || high == null || low == null || volume == null
                || !Double.isFinite(open) || !Double.isFinite(high) || !Double.isFinite(low)) {
            return false;
        }
        return open > 0 && high > 0 && low > 0 && high >= low && volume >= 0;
    }

    /** 找 date >= earliest 的第一根日 K。 */
    private static TargetBar findTargetBar(MarketQuoteVO quote, LocalDate earliest) {
        if (quote == null || quote.getHistory() == null || earliest == null) {
            return null;
        }
        TargetBar best = null;
        for (KlinePointVO bar : quote.getHistory()) {
            LocalDate date = parseDate(bar);
            if (date == null || date.isBefore(earliest)) {
                continue;
            }
            if (best == null || date.isBefore(best.date())) {
                best = new TargetBar(date, bar);
            }
        }
        return best;
    }

    private static LocalDate parseDate(KlinePointVO bar) {
        if (bar == null || !StringUtils.hasText(bar.getDate())) {
            return null;
        }
        try {
            return LocalDate.parse(bar.getDate().trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private enum Outcome { FILLED, REJECTED, PENDING }

    private record TargetBar(LocalDate date, KlinePointVO bar) {
    }
}
