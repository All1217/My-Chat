package com.mychat.apps.papertrade.ledger;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.apps.market.MarketQuoteClient;
import com.mychat.apps.market.MarketSymbolParser;
import com.mychat.apps.market.ResolvedSymbol;
import com.mychat.apps.market.entity.vo.KlinePointVO;
import com.mychat.apps.market.entity.vo.MarketQuoteVO;
import com.mychat.apps.papertrade.PaperTradeProperties;
import com.mychat.apps.papertrade.risk.PaperRiskPolicy;
import com.mychat.apps.papertrade.risk.PaperRiskSettingsService;
import com.mychat.apps.papertrade.ledger.entity.dto.PaperOrderRequest;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.ledger.entity.po.PaperCooldown;
import com.mychat.apps.papertrade.ledger.entity.po.PaperOrder;
import com.mychat.apps.papertrade.ledger.entity.po.PaperPosition;
import com.mychat.apps.papertrade.ledger.entity.vo.PaperAccountVO;
import com.mychat.apps.papertrade.ledger.entity.vo.PaperOrderVO;
import com.mychat.apps.papertrade.ledger.entity.vo.PaperPositionVO;
import com.mychat.apps.papertrade.ledger.mapper.PaperAccountMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperCooldownMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperOrderMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperPositionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 模拟炒股账本：查询、市价撮合（含费用/T+1/冷却）、重置。
 */
@Service
public class PaperTradeService {

    private static final Logger log = LoggerFactory.getLogger(PaperTradeService.class);
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int ORDER_LIMIT = 50;
    private static final ZoneId CN_ZONE = ZoneId.of("Asia/Shanghai");

    private final PaperAccountMapper accountMapper;
    private final PaperPositionMapper positionMapper;
    private final PaperOrderMapper orderMapper;
    private final PaperCooldownMapper cooldownMapper;
    private final MarketQuoteClient quoteClient;
    private final PaperTradeProperties properties;
    private final PaperRiskSettingsService riskSettingsService;
    private final PaperRiskPolicy riskPolicy;
    private final PaperTradingSessionGuard sessionGuard;

    /** 注入账本 Mapper 与行情客户端。 */
    public PaperTradeService(PaperAccountMapper accountMapper,
                             PaperPositionMapper positionMapper,
                             PaperOrderMapper orderMapper,
                             PaperCooldownMapper cooldownMapper,
                             MarketQuoteClient quoteClient,
                             PaperTradeProperties properties,
                             @Lazy PaperRiskSettingsService riskSettingsService,
                             PaperRiskPolicy riskPolicy,
                             PaperTradingSessionGuard sessionGuard) {
        this.accountMapper = accountMapper;
        this.positionMapper = positionMapper;
        this.orderMapper = orderMapper;
        this.cooldownMapper = cooldownMapper;
        this.quoteClient = quoteClient;
        this.properties = properties;
        this.riskSettingsService = riskSettingsService;
        this.riskPolicy = riskPolicy;
        this.sessionGuard = sessionGuard;
    }

    /** 返回默认模拟账户，并按持仓市值估算权益。 */
    public PaperAccountVO getAccount() {
        return toAccountVo(requireAccount());
    }

    /** 现金加持仓市值。任一持仓行情失败时 complete=false，调用方不要据此更新高点。 */
    public EquityMark markEquity() {
        return markEquity(requireAccount());
    }

    /** 用完整权益刷新阶段高点和最大回撤；账户行锁内更新。 */
    @Transactional
    public void refreshPeak(EquityMark mark) {
        if (mark == null || !mark.complete()) {
            return;
        }
        PaperAccount account = requireAccountForUpdate();
        BigDecimal equity = mark.equity();
        BigDecimal peak = account.getPeakEquity();
        if (peak == null || equity.compareTo(peak) > 0) {
            account.setPeakEquity(equity);
            peak = equity;
        }
        if (peak.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal dd = peak.subtract(equity).max(BigDecimal.ZERO)
                    .divide(peak, 6, RoundingMode.HALF_UP);
            if (account.getMaxDrawdown() == null || dd.compareTo(account.getMaxDrawdown()) > 0) {
                account.setMaxDrawdown(dd);
            }
        }
        if (account.getStageStartedAt() == null) {
            account.setStageStartedAt(LocalDateTime.now());
        }
        accountMapper.updateById(account);
    }

    /** 权益相对阶段高点的回撤是否已达到收紧阈值。 */
    public boolean isDrawdownRestricted(BigDecimal equity) {
        return isDrawdownRestricted(requireAccount(), equity);
    }

    /** 今天是否仍在连亏暂停期内（截止日含当天）。 */
    public boolean isBuyPaused() {
        PaperAccount account = requireAccount();
        return account.getBuyPauseUntil() != null
                && !LocalDate.now().isAfter(account.getBuyPauseUntil());
    }

    /** 买入 1 手的成交额加最低佣金。 */
    public BigDecimal buyLotCost(String symbol, BigDecimal price) {
        if (price == null || price.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        ResolvedSymbol resolved = MarketSymbolParser.parse(symbol);
        int lot = resolved.cn() ? 100 : 1;
        BigDecimal notional = price.multiply(BigDecimal.valueOf(lot)).setScale(4, RoundingMode.HALF_UP);
        return notional.add(commissionOf(notional));
    }

    /** 取 1 个月行情，出场扫描用来识别跌停。 */
    public MarketQuoteVO quoteMonth(String symbol) {
        return quoteClient.fetch(symbol, "1M");
    }

    /** 列出默认账户持仓（市值用最新收盘粗算）。 */
    public List<PaperPositionVO> listPositions() {
        PaperAccount account = requireAccount();
        LocalDate today = LocalDate.now(CN_ZONE);
        List<PaperPosition> rows = positionMapper.selectList(new LambdaQueryWrapper<PaperPosition>()
                .eq(PaperPosition::getAccountId, account.getId())
                .orderByAsc(PaperPosition::getSymbol));
        List<PaperPositionVO> out = new ArrayList<>();
        for (PaperPosition row : rows) {
            PaperPositionVO vo = new PaperPositionVO();
            vo.setSymbol(row.getSymbol());
            vo.setMarket(row.getMarket());
            vo.setQty(row.getQty());
            vo.setAvailableQty(availableQty(row, today));
            vo.setAvgCost(row.getAvgCost());
            vo.setTakeProfitPct(row.getTakeProfitPct());
            vo.setStopLossPct(row.getStopLossPct());
            vo.setMaxHoldDays(row.getMaxHoldDays());
            if (row.getOpenedAt() != null) {
                vo.setOpenedAt(row.getOpenedAt().format(TS));
            }
            try {
                BigDecimal last = lastClose(row.getSymbol());
                vo.setMarketValue(last.multiply(BigDecimal.valueOf(row.getQty()))
                        .setScale(4, RoundingMode.HALF_UP));
            } catch (Exception e) {
                log.debug("持仓市值行情失败 symbol={}: {}", row.getSymbol(), e.getMessage());
            }
            out.add(vo);
        }
        return out;
    }

    /** 实体持仓列表（AI / 出场扫描用）。 */
    public List<PaperPosition> listPositionEntities() {
        PaperAccount account = requireAccount();
        LocalDate today = LocalDate.now(CN_ZONE);
        List<PaperPosition> rows = positionMapper.selectList(new LambdaQueryWrapper<PaperPosition>()
                .eq(PaperPosition::getAccountId, account.getId())
                .orderByAsc(PaperPosition::getSymbol));
        for (PaperPosition row : rows) {
            row.setAvailableQty(availableQty(row, today));
        }
        return rows;
    }

    /** 最近订单（新→旧）。 */
    public List<PaperOrderVO> listOrders() {
        PaperAccount account = requireAccount();
        List<PaperOrder> rows = orderMapper.selectList(new LambdaQueryWrapper<PaperOrder>()
                .eq(PaperOrder::getAccountId, account.getId())
                .orderByDesc(PaperOrder::getCreatedAt)
                .last("LIMIT " + ORDER_LIMIT));
        List<PaperOrderVO> out = new ArrayList<>();
        for (PaperOrder row : rows) {
            out.add(toOrderVo(row));
        }
        return out;
    }

    /** 当前仍在冷却中的标的代码集合。 */
    public Set<String> activeCooldownSymbols() {
        PaperAccount account = requireAccount();
        LocalDate today = LocalDate.now();
        List<PaperCooldown> rows = cooldownMapper.selectList(new LambdaQueryWrapper<PaperCooldown>()
                .eq(PaperCooldown::getAccountId, account.getId())
                .ge(PaperCooldown::getUntilDate, today));
        Set<String> out = new HashSet<>();
        for (PaperCooldown row : rows) {
            out.add(row.getSymbol());
        }
        return out;
    }

    /** 冷却期列表（供上下文）。 */
    public List<PaperCooldown> listActiveCooldowns() {
        PaperAccount account = requireAccount();
        LocalDate today = LocalDate.now();
        return cooldownMapper.selectList(new LambdaQueryWrapper<PaperCooldown>()
                .eq(PaperCooldown::getAccountId, account.getId())
                .ge(PaperCooldown::getUntilDate, today)
                .orderByAsc(PaperCooldown::getSymbol));
    }

    /**
     * 市价下单：账户行锁 + 幂等键 + 盘后时段/行情新鲜度校验；失败写 REJECTED 并返回订单体。
     */
    @Transactional
    public PaperOrderVO placeOrder(PaperOrderRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        String side = normalizeSide(request.getSide());
        Integer qty = request.getQty();
        if (qty == null || qty <= 0) {
            throw new IllegalArgumentException("数量必须为正整数");
        }

        ResolvedSymbol resolved = MarketSymbolParser.parse(request.getSymbol());
        if (resolved.cn() && qty % 100 != 0) {
            throw new IllegalArgumentException("A 股数量须为 100 股整数倍");
        }

        String source = StringUtils.hasText(request.getSource())
                ? request.getSource().trim().toUpperCase()
                : PaperOrder.SOURCE_MANUAL;
        String idemKey = StringUtils.hasText(request.getIdempotencyKey())
                ? request.getIdempotencyKey().trim() : null;

        // 1. 快速幂等命中：同一决策重复执行直接返回原订单
        if (idemKey != null) {
            PaperOrder existing = findByIdempotencyKey(idemKey);
            if (existing != null) {
                return toOrderVo(existing);
            }
        }

        BigDecimal price = null;
        String reject = null;
        try {
            // 2. 绕缓存拉最新行情并检查盘后时段/节假日/停牌/陈旧行情
            MarketQuoteVO quote = quoteClient.fetchFresh(resolved.symbol(), "1M");
            reject = sessionGuard.rejectReason(resolved, quote, LocalDateTime.now(CN_ZONE));
            if (reject == null) {
                price = priceOf(quote, resolved.symbol());
            }
        } catch (Exception e) {
            reject = e.getMessage();
        }

        // 3. 锁账户后再判幂等与账本，串行化并发下单
        PaperAccount account = requireAccountForUpdate();
        if (idemKey != null) {
            PaperOrder existing = findByIdempotencyKey(idemKey);
            if (existing != null) {
                return toOrderVo(existing);
            }
        }
        String orderId = UUID.randomUUID().toString().replace("-", "");
        if (rejectResult(reject) != null) {
            return toOrderVo(rejectOrder(orderId, account.getId(), side, resolved, qty, source,
                    request.getDecisionId(), idemKey, rejectResult(reject)));
        }
        if (price == null) {
            return toOrderVo(rejectOrder(orderId, account.getId(), side, resolved, qty, source,
                    request.getDecisionId(), idemKey, "QUOTE_UNAVAILABLE：无法取得最新收盘价"));
        }
        // 4. AI 参考价与执行价偏离检查
        String collar = priceCollarReject(price, request, source);
        if (collar != null) {
            return toOrderVo(rejectOrder(orderId, account.getId(), side, resolved, qty, source,
                    request.getDecisionId(), idemKey, collar));
        }

        BigDecimal realized = null;
        String exitReason = null;
        BigDecimal notional = price.multiply(BigDecimal.valueOf(qty)).setScale(4, RoundingMode.HALF_UP);
        BigDecimal fee = calcFee(side, resolved, notional);

        if (PaperOrder.SIDE_BUY.equals(side)) {
            if (isInCooldown(account.getId(), resolved.symbol())) {
                return toOrderVo(rejectOrder(orderId, account.getId(), side, resolved, qty, source,
                        request.getDecisionId(), idemKey, "IN_COOLDOWN：标的仍在冷却期"));
            }
            BigDecimal need = notional.add(fee);
            if (account.getCash().compareTo(need) < 0) {
                return toOrderVo(rejectOrder(orderId, account.getId(), side, resolved, qty, source,
                        request.getDecisionId(), idemKey,
                        "现金不足，需要 " + need + "（含费用），可用 " + account.getCash()));
            }
            PaperPosition pos = positionMapper.selectByAccountAndSymbolForUpdate(account.getId(), resolved.symbol());
            applyBuy(account, resolved, pos, qty, price, notional, fee);
        } else {
            PaperPosition pos = positionMapper.selectByAccountAndSymbolForUpdate(account.getId(), resolved.symbol());
            int avail = pos == null || pos.getAvailableQty() == null ? 0 : pos.getAvailableQty();
            if (pos != null) {
                avail = availableQty(pos, LocalDate.now(CN_ZONE));
            }
            if (pos == null || avail < qty) {
                int have = pos == null ? 0 : avail;
                return toOrderVo(rejectOrder(orderId, account.getId(), side, resolved, qty, source,
                        request.getDecisionId(), idemKey,
                        "可卖不足（T+1），可卖 " + have + "，卖出 " + qty));
            }
            realized = price.subtract(pos.getAvgCost() == null ? BigDecimal.ZERO : pos.getAvgCost())
                    .multiply(BigDecimal.valueOf(qty)).subtract(fee)
                    .setScale(4, RoundingMode.HALF_UP);
            exitReason = resolveExit(request, source);
            applySell(account, pos, qty, notional, fee);
            updateLossStreak(account, exitReason);
        }

        PaperOrder filled = new PaperOrder();
        filled.setId(orderId);
        filled.setAccountId(account.getId());
        filled.setSide(side);
        filled.setSymbol(resolved.symbol());
        filled.setMarket(resolved.market());
        filled.setQty(qty);
        filled.setFillPrice(price);
        filled.setFee(fee);
        filled.setSource(source);
        filled.setDecisionId(request.getDecisionId());
        filled.setIdempotencyKey(idemKey);
        filled.setRealizedPnl(realized);
        filled.setExitReason(exitReason);
        filled.setStatus(PaperOrder.STATUS_FILLED);
        orderMapper.insert(filled);
        log.info("模拟成交 {} {} x{} @{} fee={} source={}",
                side, resolved.symbol(), qty, price, fee, source);
        return toOrderVo(filled);
    }

    /** 清空持仓、订单与冷却，现金回到 initial_cash；不删研究卡片（含自选）。 */
    @Transactional
    public PaperAccountVO resetAccount() {
        PaperAccount account = requireAccountForUpdate();
        clearLedger(account.getId());
        restoreCashAndRisk(account);
        accountMapper.updateById(account);
        return toAccountVo(account);
    }

    /** 修改初始资金；无持仓时同步可用现金与阶段高点。 */
    @Transactional
    public PaperAccountVO updateInitialCash(BigDecimal initialCash) {
        if (initialCash == null || initialCash.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("初始资金必须大于 0");
        }
        PaperAccount account = requireAccountForUpdate();
        BigDecimal cash = initialCash.setScale(4, RoundingMode.HALF_UP);
        account.setInitialCash(cash);
        Long posCount = positionMapper.selectCount(new LambdaQueryWrapper<PaperPosition>()
                .eq(PaperPosition::getAccountId, account.getId()));
        if (posCount == null || posCount == 0L) {
            account.setCash(cash);
            account.setPeakEquity(cash);
        }
        account.setUpdatedAt(LocalDateTime.now());
        accountMapper.updateById(account);
        return toAccountVo(account);
    }

    /** 仅清持仓/订单/冷却（供 wipe 复用）。 */
    public void clearLedger(String accountId) {
        positionMapper.delete(new LambdaQueryWrapper<PaperPosition>()
                .eq(PaperPosition::getAccountId, accountId));
        orderMapper.delete(new LambdaQueryWrapper<PaperOrder>()
                .eq(PaperOrder::getAccountId, accountId));
        cooldownMapper.delete(new LambdaQueryWrapper<PaperCooldown>()
                .eq(PaperCooldown::getAccountId, accountId));
    }

    /** 现金与风控字段回到初始态。 */
    public void restoreCashAndRisk(PaperAccount account) {
        BigDecimal cash = account.getInitialCash() != null
                ? account.getInitialCash()
                : (properties.getInitialCash() == null
                ? new BigDecimal("1000000")
                : properties.getInitialCash());
        account.setCash(cash.setScale(4, RoundingMode.HALF_UP));
        account.setPeakEquity(account.getCash());
        account.setMaxDrawdown(BigDecimal.ZERO);
        account.setLossStreak(0);
        account.setBuyPauseUntil(null);
        account.setStageStartedAt(LocalDateTime.now());
        account.setUpdatedAt(LocalDateTime.now());
    }

    /** 确保默认账户存在。 */
    public PaperAccount requireAccount() {
        PaperAccount account = accountMapper.selectById(PaperAccount.DEFAULT_ID);
        if (account != null) {
            return account;
        }
        BigDecimal cash = properties.getInitialCash() == null
                ? new BigDecimal("1000000")
                : properties.getInitialCash().setScale(4, RoundingMode.HALF_UP);
        PaperAccount seed = new PaperAccount();
        seed.setId(PaperAccount.DEFAULT_ID);
        seed.setName("默认模拟账户");
        seed.setCash(cash);
        seed.setInitialCash(cash);
        seed.setPeakEquity(cash);
        seed.setMaxDrawdown(BigDecimal.ZERO);
        seed.setLossStreak(0);
        seed.setStageStartedAt(LocalDateTime.now());
        accountMapper.insert(seed);
        return seed;
    }

    /** 行锁读取默认账户；不存在时先补种再锁。 */
    public PaperAccount requireAccountForUpdate() {
        PaperAccount account = accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID);
        if (account != null) {
            return account;
        }
        requireAccount();
        return accountMapper.selectByIdForUpdate(PaperAccount.DEFAULT_ID);
    }

    /** 取东财 1M 行情最新收盘价。 */
    public BigDecimal lastClose(String symbol) {
        return priceOf(quoteClient.fetch(symbol, "1M"), symbol);
    }

    /** 从行情对象解析最新价，优先 lastPrice，其次最后一根日 K 收盘。 */
    private static BigDecimal priceOf(MarketQuoteVO quote, String symbol) {
        if (quote == null) {
            throw new IllegalArgumentException("QUOTE_UNAVAILABLE：无法取得最新收盘价：" + symbol);
        }
        if (quote.getLastPrice() != null && quote.getLastPrice() > 0) {
            return BigDecimal.valueOf(quote.getLastPrice()).setScale(4, RoundingMode.HALF_UP);
        }
        if (quote.getHistory() != null && !quote.getHistory().isEmpty()) {
            Double close = quote.getHistory().get(quote.getHistory().size() - 1).getClose();
            if (close != null && close > 0) {
                return BigDecimal.valueOf(close).setScale(4, RoundingMode.HALF_UP);
            }
        }
        throw new IllegalArgumentException("QUOTE_UNAVAILABLE：无法取得最新收盘价：" + symbol);
    }

    /** 按幂等键查询已有订单。 */
    private PaperOrder findByIdempotencyKey(String key) {
        return orderMapper.selectOne(new LambdaQueryWrapper<PaperOrder>()
                .eq(PaperOrder::getIdempotencyKey, key)
                .last("LIMIT 1"));
    }

    /** 把守卫返回的原因码转成可读拒单文案；null 保持通过。 */
    private static String rejectResult(String reject) {
        if (!StringUtils.hasText(reject)) {
            return null;
        }
        return switch (reject) {
            case "OUTSIDE_TRADING_WINDOW" -> "OUTSIDE_TRADING_WINDOW：当前为盘后收盘价模拟，仅交易日收盘后允许下单";
            case "MARKET_CLOSED" -> "MARKET_CLOSED：当前非交易日或行情尚未更新";
            case "SUSPENDED" -> "SUSPENDED：标的停牌或无成交";
            case "QUOTE_UNAVAILABLE" -> "QUOTE_UNAVAILABLE：无法取得最新行情";
            default -> reject;
        };
    }

    /** AI 参考价与执行价偏离超过价格笼子时拒单。 */
    private String priceCollarReject(BigDecimal price, PaperOrderRequest request, String source) {
        if (!PaperOrder.SOURCE_AI.equals(source) || request.getReferencePrice() == null
                || request.getReferencePrice().compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        BigDecimal ref = request.getReferencePrice();
        BigDecimal diffPct = price.subtract(ref).abs().divide(ref, 6, RoundingMode.HALF_UP);
        double max = properties.getPriceCollarPct() <= 0 ? 0.02 : properties.getPriceCollarPct();
        if (diffPct.doubleValue() > max) {
            return "PRICE_COLLAR：参考价 " + ref + "，执行价 " + price
                    + "，偏离 " + diffPct.multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP)
                    + "% 超过 " + BigDecimal.valueOf(max * 100).setScale(2, RoundingMode.HALF_UP) + "%";
        }
        return null;
    }

    static String normalizeSide(String raw) {
        if (!StringUtils.hasText(raw)) {
            throw new IllegalArgumentException("请指定买卖方向 BUY 或 SELL");
        }
        String side = raw.trim().toUpperCase();
        if (!PaperOrder.SIDE_BUY.equals(side) && !PaperOrder.SIDE_SELL.equals(side)) {
            throw new IllegalArgumentException("买卖方向须为 BUY 或 SELL");
        }
        return side;
    }

    /** 实时可卖数量：当日锁定数量只在买入当天生效，次日自动释放。 */
    static int availableQty(PaperPosition pos, LocalDate today) {
        if (pos == null) {
            return 0;
        }
        int qty = pos.getQty() == null ? 0 : pos.getQty();
        int locked = pos.getLockedQty() == null ? 0 : pos.getLockedQty();
        if (today == null || pos.getLockedBuyDate() == null
                || !today.equals(pos.getLockedBuyDate())) {
            locked = 0;
        }
        return Math.max(0, qty - Math.min(Math.max(locked, 0), qty));
    }

    private BigDecimal calcFee(String side, ResolvedSymbol resolved, BigDecimal notional) {
        BigDecimal fee = commissionOf(notional);
        if (PaperOrder.SIDE_SELL.equals(side) && resolved.cn()) {
            BigDecimal stamp = properties.getStampDutyRate() == null
                    ? BigDecimal.ZERO : properties.getStampDutyRate();
            fee = fee.add(notional.multiply(stamp).setScale(4, RoundingMode.HALF_UP));
        }
        return fee;
    }

    /** 佣金 = max(成交额 × 费率, 最低佣金)。 */
    private BigDecimal commissionOf(BigDecimal notional) {
        BigDecimal commissionRate = properties.getCommissionRate() == null
                ? BigDecimal.ZERO : properties.getCommissionRate();
        BigDecimal fee = notional.multiply(commissionRate).setScale(4, RoundingMode.HALF_UP);
        BigDecimal min = properties.getMinCommission() == null
                ? BigDecimal.ZERO : properties.getMinCommission();
        if (fee.compareTo(min) < 0) {
            return min.setScale(4, RoundingMode.HALF_UP);
        }
        return fee;
    }

    /** 止损累加连亏并可能暂停开仓；其他卖出把连亏清零。 */
    private void updateLossStreak(PaperAccount account, String exitReason) {
        if (PaperOrder.EXIT_STOP_LOSS.equals(exitReason)) {
            int streak = (account.getLossStreak() == null ? 0 : account.getLossStreak()) + 1;
            account.setLossStreak(streak);
            var risk = riskSettingsService.requireSettings();
            int limit = risk.getLossStreakLimit() == null || risk.getLossStreakLimit() <= 0
                    ? 3 : risk.getLossStreakLimit();
            if (streak >= limit) {
                int days = risk.getBuyPauseDays() == null || risk.getBuyPauseDays() < 0
                        ? 2 : risk.getBuyPauseDays();
                account.setBuyPauseUntil(PaperTradeCalendar.plusWeekdays(LocalDate.now(CN_ZONE), days));
            }
        } else {
            account.setLossStreak(0);
        }
        accountMapper.updateById(account);
    }

    private static String resolveExit(PaperOrderRequest request, String source) {
        if (request != null && StringUtils.hasText(request.getExitReason())) {
            return request.getExitReason().trim().toUpperCase();
        }
        if (PaperOrder.SOURCE_AI.equals(source)) {
            return PaperOrder.EXIT_AI;
        }
        return PaperOrder.EXIT_MANUAL;
    }

    private EquityMark markEquity(PaperAccount account) {
        BigDecimal equity = account.getCash() == null ? BigDecimal.ZERO : account.getCash();
        boolean complete = true;
        List<PaperPosition> rows = positionMapper.selectList(new LambdaQueryWrapper<PaperPosition>()
                .eq(PaperPosition::getAccountId, account.getId()));
        for (PaperPosition row : rows) {
            int qty = row.getQty() == null ? 0 : row.getQty();
            if (qty <= 0) {
                continue;
            }
            try {
                equity = equity.add(lastClose(row.getSymbol()).multiply(BigDecimal.valueOf(qty)));
            } catch (Exception e) {
                complete = false;
                log.debug("权益行情失败 symbol={}: {}", row.getSymbol(), e.getMessage());
            }
        }
        return new EquityMark(equity.setScale(4, RoundingMode.HALF_UP), complete);
    }

    private boolean isDrawdownRestricted(PaperAccount account, BigDecimal equity) {
        BigDecimal peak = account.getPeakEquity();
        if (peak == null || peak.compareTo(BigDecimal.ZERO) <= 0 || equity == null) {
            return false;
        }
        var risk = riskSettingsService.requireSettings();
        double threshold = risk.getDrawdownRestrictPct() == null || risk.getDrawdownRestrictPct() <= 0
                ? (properties.getDrawdownRestrictPct() <= 0 ? 0.08 : properties.getDrawdownRestrictPct())
                : risk.getDrawdownRestrictPct();
        BigDecimal dd = peak.subtract(equity).max(BigDecimal.ZERO)
                .divide(peak, 6, RoundingMode.HALF_UP);
        return dd.doubleValue() >= threshold;
    }

    private void applyBuy(PaperAccount account, ResolvedSymbol resolved, PaperPosition pos, int qty,
                          BigDecimal price, BigDecimal notional, BigDecimal fee) {
        account.setCash(account.getCash().subtract(notional).subtract(fee)
                .setScale(4, RoundingMode.HALF_UP));
        accountMapper.updateById(account);

        LocalDateTime now = LocalDateTime.now(CN_ZONE);
        LocalDate today = now.toLocalDate();
        PaperRiskPolicy.ExitPolicy policy = riskPolicy.policyFor(resolved.symbol(), null);
        if (pos == null) {
            pos = new PaperPosition();
            pos.setId(UUID.randomUUID().toString().replace("-", ""));
            pos.setAccountId(account.getId());
            pos.setSymbol(resolved.symbol());
            pos.setMarket(resolved.market());
            pos.setQty(qty);
            pos.setLockedQty(qty);
            pos.setLockedBuyDate(today);
            pos.setAvailableQty(0);
            pos.setAvgCost(price);
            pos.setOpenedAt(now);
            pos.setTakeProfitPct(policy.takeProfitPct());
            pos.setStopLossPct(policy.stopLossPct());
            pos.setMaxHoldDays(policy.maxHoldDays());
            positionMapper.insert(pos);
            return;
        }
        BigDecimal oldCost = pos.getAvgCost().multiply(BigDecimal.valueOf(pos.getQty()));
        int newQty = pos.getQty() + qty;
        BigDecimal avg = oldCost.add(notional)
                .divide(BigDecimal.valueOf(newQty), 4, RoundingMode.HALF_UP);
        // 当日新买数量全部锁定；此前日期的旧仓保持可卖
        int newLocked = today.equals(pos.getLockedBuyDate())
                ? (pos.getLockedQty() == null ? 0 : pos.getLockedQty()) + qty : qty;
        pos.setQty(newQty);
        pos.setLockedQty(newLocked);
        pos.setLockedBuyDate(today);
        pos.setAvgCost(avg);
        pos.setOpenedAt(now);
        pos.setTakeProfitPct(policy.takeProfitPct());
        pos.setStopLossPct(policy.stopLossPct());
        pos.setMaxHoldDays(policy.maxHoldDays());
        pos.setAvailableQty(availableQty(pos, today));
        positionMapper.updateById(pos);
    }

    private void applySell(PaperAccount account, PaperPosition pos, int qty,
                           BigDecimal notional, BigDecimal fee) {
        account.setCash(account.getCash().add(notional).subtract(fee)
                .setScale(4, RoundingMode.HALF_UP));
        accountMapper.updateById(account);
        int left = pos.getQty() - qty;
        if (left == 0) {
            positionMapper.deleteById(pos.getId());
        } else {
            LocalDate today = LocalDate.now(CN_ZONE);
            pos.setQty(left);
            // 昨仓锁定已过期时清掉；当日锁定保持不动
            if (pos.getLockedBuyDate() != null && pos.getLockedBuyDate().isBefore(today)) {
                pos.setLockedQty(0);
                pos.setLockedBuyDate(null);
            }
            pos.setAvailableQty(availableQty(pos, today));
            positionMapper.updateById(pos);
        }
        PaperRiskPolicy.ExitPolicy policy = riskPolicy.policyFor(pos.getSymbol(), null);
        writeCooldown(account.getId(), pos.getSymbol(), policy.cooldownDays());
    }

    private void writeCooldown(String accountId, String symbol, int days) {
        LocalDate until = LocalDate.now(CN_ZONE).plusDays(Math.max(0, days));
        PaperCooldown existing = cooldownMapper.selectOne(new LambdaQueryWrapper<PaperCooldown>()
                .eq(PaperCooldown::getAccountId, accountId)
                .eq(PaperCooldown::getSymbol, symbol)
                .last("LIMIT 1"));
        if (existing == null) {
            PaperCooldown row = new PaperCooldown();
            row.setAccountId(accountId);
            row.setSymbol(symbol);
            row.setUntilDate(until);
            cooldownMapper.insert(row);
        } else {
            existing.setUntilDate(until);
            cooldownMapper.update(existing, new LambdaQueryWrapper<PaperCooldown>()
                    .eq(PaperCooldown::getAccountId, accountId)
                    .eq(PaperCooldown::getSymbol, symbol));
        }
    }

    private boolean isInCooldown(String accountId, String symbol) {
        PaperCooldown row = cooldownMapper.selectOne(new LambdaQueryWrapper<PaperCooldown>()
                .eq(PaperCooldown::getAccountId, accountId)
                .eq(PaperCooldown::getSymbol, symbol)
                .ge(PaperCooldown::getUntilDate, LocalDate.now(CN_ZONE))
                .last("LIMIT 1"));
        return row != null;
    }

    private PaperOrder rejectOrder(String id, String accountId, String side,
                                   ResolvedSymbol resolved, int qty, String source,
                                   String decisionId, String idempotencyKey, String reason) {
        PaperOrder rejected = new PaperOrder();
        rejected.setId(id);
        rejected.setAccountId(accountId);
        rejected.setSide(side);
        rejected.setSymbol(resolved.symbol());
        rejected.setMarket(resolved.market());
        rejected.setQty(qty);
        rejected.setFee(BigDecimal.ZERO);
        rejected.setSource(source);
        rejected.setDecisionId(decisionId);
        rejected.setIdempotencyKey(idempotencyKey);
        rejected.setStatus(PaperOrder.STATUS_REJECTED);
        rejected.setRejectReason(reason == null ? "拒单" : truncate(reason, 500));
        orderMapper.insert(rejected);
        return rejected;
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private PaperAccountVO toAccountVo(PaperAccount account) {
        EquityMark mark = markEquity(account);
        PaperAccountVO vo = new PaperAccountVO();
        vo.setId(account.getId());
        vo.setName(account.getName());
        vo.setCash(account.getCash());
        vo.setInitialCash(account.getInitialCash());
        vo.setEquity(mark.equity());
        vo.setPeakEquity(account.getPeakEquity());
        BigDecimal peak = account.getPeakEquity();
        if (peak != null && peak.compareTo(BigDecimal.ZERO) > 0) {
            vo.setDrawdownPct(peak.subtract(mark.equity()).max(BigDecimal.ZERO)
                    .divide(peak, 6, RoundingMode.HALF_UP));
        } else {
            vo.setDrawdownPct(BigDecimal.ZERO);
        }
        vo.setLossStreak(account.getLossStreak() == null ? 0 : account.getLossStreak());
        if (account.getBuyPauseUntil() != null) {
            vo.setBuyPauseUntil(account.getBuyPauseUntil().toString());
        }
        vo.setDrawdownRestricted(isDrawdownRestricted(account, mark.equity()));
        return vo;
    }

    /** 权益估算。complete 为 false 表示有持仓没取到行情。 */
    public record EquityMark(BigDecimal equity, boolean complete) {
    }

    private static PaperOrderVO toOrderVo(PaperOrder row) {
        PaperOrderVO vo = new PaperOrderVO();
        vo.setId(row.getId());
        vo.setSide(row.getSide());
        vo.setSymbol(row.getSymbol());
        vo.setMarket(row.getMarket());
        vo.setQty(row.getQty());
        vo.setFillPrice(row.getFillPrice());
        vo.setFee(row.getFee());
        vo.setSource(row.getSource());
        vo.setDecisionId(row.getDecisionId());
        vo.setStatus(row.getStatus());
        vo.setRejectReason(row.getRejectReason());
        if (row.getCreatedAt() != null) {
            vo.setCreatedAt(row.getCreatedAt().format(TS));
        }
        return vo;
    }
}
