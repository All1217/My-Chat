package com.mychat.apps.papertrade.replay;

import com.mychat.apps.papertrade.performance.entity.vo.PaperPerformancePointVO;
import com.mychat.apps.papertrade.performance.entity.vo.PerformanceMetricsVO;
import com.mychat.apps.papertrade.replay.PaperReplayEngine.ReplayFill;
import com.mychat.apps.papertrade.replay.PaperReplayEngine.ReplaySnapshot;
import com.mychat.apps.papertrade.replay.PaperReplayEngine.VariantResult;
import com.mychat.apps.papertrade.replay.entity.po.PaperReplayFill;
import com.mychat.apps.papertrade.replay.entity.po.PaperReplayRun;
import com.mychat.apps.papertrade.replay.entity.po.PaperReplaySnapshot;
import com.mychat.apps.papertrade.replay.entity.po.PaperReplayVariant;
import com.mychat.apps.papertrade.replay.mapper.PaperReplayFillMapper;
import com.mychat.apps.papertrade.replay.mapper.PaperReplayRunMapper;
import com.mychat.apps.papertrade.replay.mapper.PaperReplaySnapshotMapper;
import com.mychat.apps.papertrade.replay.mapper.PaperReplayVariantMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 回放结果事务落库：失败整体回滚，不污染实时账本。 */
@Component
@RequiredArgsConstructor
public class PaperReplayStore {

    private final PaperReplayRunMapper runMapper;
    private final PaperReplayVariantMapper variantMapper;
    private final PaperReplaySnapshotMapper snapshotMapper;
    private final PaperReplayFillMapper fillMapper;

    /** 原子保存全部参数组的结果并把运行置为 SUCCEEDED。 */
    @Transactional
    public void saveResult(PaperReplayRun run, List<PaperReplayVariant> variants,
                           List<VariantResult> results) {
        PaperReplayRun current = runMapper.selectById(run.getId());
        if (current == null || !PaperReplayRun.STATUS_RUNNING.equals(current.getStatus())) {
            throw new IllegalStateException("回放已取消或状态变化，放弃落库");
        }
        Map<String, PaperReplayVariant> byLabel = new HashMap<>();
        for (PaperReplayVariant v : variants) {
            byLabel.put(v.getLabel(), v);
        }
        for (VariantResult r : results) {
            PaperReplayVariant row = byLabel.get(r.label());
            if (row == null) {
                continue;
            }
            applyMetrics(row, r);
            variantMapper.updateById(row);
            insertSnapshots(run.getId(), row.getId(), r);
            insertFills(run.getId(), row.getId(), r);
        }
        run.setStatus(PaperReplayRun.STATUS_SUCCEEDED);
        run.setErrorMessage(null);
        run.setFinishedAt(LocalDateTime.now());
        runMapper.updateById(run);
    }

    private static void applyMetrics(PaperReplayVariant row, VariantResult r) {
        row.setFinalEquity(r.finalEquity());
        PerformanceMetricsVO m = r.metrics();
        if (m != null) {
            row.setTwr(m.getTwr());
            row.setBenchmarkReturn(m.getBenchmarkReturn());
            row.setExcessReturn(m.getExcessReturn());
            row.setSharpe(m.getSharpe());
            row.setVolatility(m.getVolatility());
            row.setMaxDrawdown(m.getMaxDrawdown());
            row.setTurnoverRate(m.getTurnoverRate());
            row.setCostRatio(m.getCostRatio());
            row.setTotalFee(m.getTotalFee());
            row.setTotalTradedNotional(m.getTotalTradedNotional());
            row.setSnapshotCount(m.getSnapshotCount());
        }
        row.setRoundTripCount(r.roundTrips().roundTrips());
        row.setWinRate(r.roundTrips().winRate());
        row.setPayoffRatio(r.roundTrips().payoffRatio());
        row.setAvgHoldDays(r.roundTrips().avgHoldDays());
        applySample(row, r.inSample(), true);
        applySample(row, r.outSample(), false);
    }

    private static void applySample(PaperReplayVariant row, PerformanceMetricsVO m, boolean in) {
        if (m == null) {
            return;
        }
        if (in) {
            row.setInSampleTwr(m.getTwr());
            row.setInSampleBenchmarkReturn(m.getBenchmarkReturn());
            row.setInSampleExcessReturn(m.getExcessReturn());
            row.setInSampleSharpe(m.getSharpe());
            row.setInSampleMaxDrawdown(m.getMaxDrawdown());
        } else {
            row.setOutSampleTwr(m.getTwr());
            row.setOutSampleBenchmarkReturn(m.getBenchmarkReturn());
            row.setOutSampleExcessReturn(m.getExcessReturn());
            row.setOutSampleSharpe(m.getSharpe());
            row.setOutSampleMaxDrawdown(m.getMaxDrawdown());
        }
    }

    private void insertSnapshots(String runId, String variantId, VariantResult r) {
        List<ReplaySnapshot> snaps = r.snapshots();
        List<PaperPerformancePointVO> series = r.series();
        for (int i = 0; i < snaps.size(); i++) {
            ReplaySnapshot s = snaps.get(i);
            PaperReplaySnapshot row = new PaperReplaySnapshot();
            row.setId(UUID.randomUUID().toString().replace("-", ""));
            row.setRunId(runId);
            row.setVariantId(variantId);
            row.setTradeDate(s.tradeDate());
            row.setCash(s.cash());
            row.setMarketValue(s.marketValue());
            row.setEquity(s.equity());
            row.setBenchmarkClose(s.benchmarkClose());
            if (series != null && i < series.size()) {
                PaperPerformancePointVO p = series.get(i);
                row.setEquityIndex(p.getEquityIndex());
                row.setBenchmarkIndex(p.getBenchmarkIndex());
                row.setDrawdown(p.getDrawdown());
                row.setInSample(p.getInSample());
            }
            snapshotMapper.insert(row);
        }
    }

    private void insertFills(String runId, String variantId, VariantResult r) {
        for (ReplayFill f : r.fills()) {
            PaperReplayFill row = new PaperReplayFill();
            row.setId(UUID.randomUUID().toString().replace("-", ""));
            row.setRunId(runId);
            row.setVariantId(variantId);
            row.setTradeDate(f.tradeDate());
            row.setSide(f.side());
            row.setSymbol(f.symbol());
            row.setQty(f.qty());
            row.setOpenPrice(f.openPrice());
            row.setFillPrice(f.fillPrice());
            row.setCommission(f.commission());
            row.setStampDuty(f.stampDuty());
            row.setTransferFee(f.transferFee());
            row.setTotalFee(f.totalFee());
            row.setRealizedPnl(f.realizedPnl());
            row.setExitReason(f.exitReason());
            fillMapper.insert(row);
        }
    }
}
