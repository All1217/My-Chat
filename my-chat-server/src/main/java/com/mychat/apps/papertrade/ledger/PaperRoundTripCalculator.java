package com.mychat.apps.papertrade.ledger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 按 FIFO 把卖出与买入批次配对，统计完整买卖回合。 */
public final class PaperRoundTripCalculator {

    private PaperRoundTripCalculator() {
    }

    /** 一笔成交输入（按时间顺序传入）。 */
    public record Fill(LocalDate date, String symbol, String side, int qty,
                       BigDecimal price, BigDecimal fee, String exitReason) {
    }

    /** 一个完整回合（一次卖出成交匹配到的 FIFO 买入成本）。 */
    public record RoundTrip(String symbol, LocalDate buyDate, LocalDate sellDate, int qty,
                            BigDecimal pnl, String exitReason, int holdDays) {
    }

    /** 回合统计结果。 */
    public record Summary(int roundTrips, BigDecimal winRate, BigDecimal payoffRatio,
                          BigDecimal avgHoldDays, List<RoundTrip> details) {
    }

    /** 计算回合统计；无卖出成交返回 0 回合与 null 比率。 */
    public static Summary calculate(List<Fill> fills) {
        if (fills == null || fills.isEmpty()) {
            return new Summary(0, null, null, null, List.of());
        }
        Map<String, Deque<Lot>> lots = new HashMap<>();
        List<RoundTrip> rounds = new ArrayList<>();
        for (Fill f : fills) {
            if (f == null || f.symbol() == null || f.date() == null || f.price() == null
                    || f.qty() <= 0) {
                continue;
            }
            String side = f.side() == null ? "" : f.side().trim().toUpperCase();
            if ("BUY".equals(side)) {
                BigDecimal fee = f.fee() == null ? BigDecimal.ZERO : f.fee();
                BigDecimal totalCost = f.price().multiply(BigDecimal.valueOf(f.qty())).add(fee);
                BigDecimal unitCost = totalCost.divide(BigDecimal.valueOf(f.qty()), 12, RoundingMode.HALF_UP);
                lots.computeIfAbsent(f.symbol(), k -> new ArrayDeque<>())
                        .addLast(new Lot(f.qty(), unitCost, f.date()));
            } else if ("SELL".equals(side)) {
                roundForSell(f, lots.get(f.symbol()), rounds);
            }
        }
        return summarize(rounds);
    }

    private static void roundForSell(Fill f, Deque<Lot> queue, List<RoundTrip> rounds) {
        if (queue == null || queue.isEmpty()) {
            return;
        }
        BigDecimal sellFee = f.fee() == null ? BigDecimal.ZERO : f.fee();
        BigDecimal feePerShare = sellFee.divide(BigDecimal.valueOf(f.qty()), 12, RoundingMode.HALF_UP);
        int remaining = f.qty();
        int matched = 0;
        BigDecimal pnl = BigDecimal.ZERO;
        LocalDate firstBuyDate = null;
        while (remaining > 0 && !queue.isEmpty()) {
            Lot lot = queue.peekFirst();
            int take = Math.min(remaining, lot.qty);
            BigDecimal buyCost = lot.unitCost.multiply(BigDecimal.valueOf(take));
            BigDecimal sellProceeds = f.price().multiply(BigDecimal.valueOf(take))
                    .subtract(feePerShare.multiply(BigDecimal.valueOf(take)));
            pnl = pnl.add(sellProceeds.subtract(buyCost));
            if (firstBuyDate == null) {
                firstBuyDate = lot.date;
            }
            matched += take;
            remaining -= take;
            lot.qty -= take;
            if (lot.qty <= 0) {
                queue.removeFirst();
            }
        }
        if (matched > 0) {
            int holdDays = firstBuyDate == null ? 0 : PaperTradeCalendar.weekdaysSince(firstBuyDate, f.date());
            rounds.add(new RoundTrip(f.symbol(), firstBuyDate, f.date(), matched,
                    pnl.setScale(4, RoundingMode.HALF_UP), f.exitReason(), holdDays));
        }
    }

    private static Summary summarize(List<RoundTrip> rounds) {
        int count = rounds.size();
        if (count == 0) {
            return new Summary(0, null, null, null, List.of());
        }
        int wins = 0;
        int losses = 0;
        BigDecimal winSum = BigDecimal.ZERO;
        BigDecimal lossSum = BigDecimal.ZERO;
        int holdSum = 0;
        for (RoundTrip r : rounds) {
            holdSum += r.holdDays();
            if (r.pnl().compareTo(BigDecimal.ZERO) > 0) {
                wins++;
                winSum = winSum.add(r.pnl());
            } else if (r.pnl().compareTo(BigDecimal.ZERO) < 0) {
                losses++;
                lossSum = lossSum.add(r.pnl().abs());
            }
        }
        BigDecimal winRate = BigDecimal.valueOf(wins)
                .divide(BigDecimal.valueOf(count), 6, RoundingMode.HALF_UP);
        BigDecimal payoff = null;
        if (wins > 0 && losses > 0 && lossSum.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal avgWin = winSum.divide(BigDecimal.valueOf(wins), 12, RoundingMode.HALF_UP);
            BigDecimal avgLoss = lossSum.divide(BigDecimal.valueOf(losses), 12, RoundingMode.HALF_UP);
            payoff = avgWin.divide(avgLoss, 6, RoundingMode.HALF_UP);
        }
        BigDecimal avgHold = BigDecimal.valueOf(holdSum)
                .divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
        return new Summary(count, winRate, payoff, avgHold, List.copyOf(rounds));
    }

    /** FIFO 买入批次。 */
    private static final class Lot {
        private int qty;
        private final BigDecimal unitCost;
        private final LocalDate date;

        private Lot(int qty, BigDecimal unitCost, LocalDate date) {
            this.qty = qty;
            this.unitCost = unitCost;
            this.date = date;
        }
    }
}
