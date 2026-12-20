package com.mychat.apps.papertrade.corporate;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.market.MarketSymbolParser;
import com.mychat.apps.market.ResolvedSymbol;
import com.mychat.apps.papertrade.corporate.entity.dto.PaperCorporateActionRequest;
import com.mychat.apps.papertrade.corporate.entity.po.PaperCorporateAction;
import com.mychat.apps.papertrade.corporate.entity.po.PaperCorporateActionApply;
import com.mychat.apps.papertrade.corporate.entity.vo.PaperCorporateActionVO;
import com.mychat.apps.papertrade.corporate.mapper.PaperCorporateActionApplyMapper;
import com.mychat.apps.papertrade.corporate.mapper.PaperCorporateActionMapper;
import com.mychat.apps.papertrade.ledger.PaperTradeService;
import com.mychat.apps.papertrade.ledger.entity.po.PaperAccount;
import com.mychat.apps.papertrade.ledger.entity.po.PaperCashLedger;
import com.mychat.apps.papertrade.ledger.entity.po.PaperPosition;
import com.mychat.apps.papertrade.ledger.mapper.PaperAccountMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperCashLedgerMapper;
import com.mychat.apps.papertrade.ledger.mapper.PaperPositionMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 公司行为事件管理与除权应用。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaperCorporateActionService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PaperCorporateActionMapper actionMapper;
    private final PaperCorporateActionApplyMapper applyMapper;
    private final PaperAccountMapper accountMapper;
    private final PaperPositionMapper positionMapper;
    private final PaperCashLedgerMapper cashLedgerMapper;
    private final PaperTradeService tradeService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** 新增公司行为事件。 */
    @Transactional
    public PaperCorporateActionVO create(PaperCorporateActionRequest req) {
        if (req == null || !StringUtils.hasText(req.getSymbol())) {
            throw new IllegalArgumentException("股票代码不能为空");
        }
        if (req.getExDate() == null) {
            throw new IllegalArgumentException("除权日不能为空");
        }
        ResolvedSymbol resolved = MarketSymbolParser.parse(req.getSymbol().trim());
        String type = req.getType() == null ? "" : req.getType().trim().toUpperCase();
        validateEvent(type, req);
        PaperCorporateAction event = new PaperCorporateAction();
        event.setId(UUID.randomUUID().toString().replace("-", ""));
        event.setSymbol(resolved.symbol());
        event.setMarket(resolved.market());
        event.setExDate(req.getExDate());
        event.setType(type);
        event.setCashPerShare(req.getCashPerShare());
        event.setTaxRate(req.getTaxRate() == null ? BigDecimal.ZERO : req.getTaxRate());
        event.setSharesPerShare(req.getSharesPerShare());
        event.setSplitRatio(req.getSplitRatio());
        event.setRightsRatio(req.getRightsRatio());
        event.setSubscriptionPrice(req.getSubscriptionPrice());
        event.setNote(clip(req.getNote(), 500));
        actionMapper.insert(event);
        return toVo(event, false);
    }

    /** 事件列表（按除权日倒序）。 */
    public List<PaperCorporateActionVO> list() {
        List<PaperCorporateAction> events = actionMapper.selectList(new LambdaQueryWrapper<PaperCorporateAction>()
                .orderByDesc(PaperCorporateAction::getExDate)
                .orderByDesc(PaperCorporateAction::getCreatedAt));
        List<PaperCorporateActionApply> applies = applyMapper.selectList(
                new LambdaQueryWrapper<PaperCorporateActionApply>()
                        .eq(PaperCorporateActionApply::getAccountId, PaperAccount.DEFAULT_ID));
        java.util.Set<String> appliedIds = new java.util.HashSet<>();
        for (PaperCorporateActionApply apply : applies) {
            appliedIds.add(apply.getEventId());
        }
        List<PaperCorporateActionVO> out = new ArrayList<>();
        for (PaperCorporateAction event : events) {
            out.add(toVo(event, appliedIds.contains(event.getId())));
        }
        return out;
    }

    /** 删除尚未应用的纯事件记录。 */
    @Transactional
    public void delete(String id) {
        if (!StringUtils.hasText(id)) {
            throw new IllegalArgumentException("事件 ID 不能为空");
        }
        Long applied = applyMapper.selectCount(new LambdaQueryWrapper<PaperCorporateActionApply>()
                .eq(PaperCorporateActionApply::getEventId, id.trim()));
        if (applied != null && applied > 0) {
            throw new IllegalStateException("事件已应用，不能删除");
        }
        actionMapper.deleteById(id.trim());
    }

    /** 默认账户应用所有到期事件。 */
    @Transactional
    public int applyDue(LocalDate today) {
        PaperAccount account = tradeService.requireAccountForUpdate();
        return applyDueForAccount(account, today);
    }

    /** 指定账户应用 exDate <= today 的事件；账户行锁由调用方持有。 */
    @Transactional
    public int applyDueForAccount(PaperAccount account, LocalDate today) {
        if (account == null || today == null) {
            return 0;
        }
        List<PaperCorporateAction> events = actionMapper.selectList(
                new LambdaQueryWrapper<PaperCorporateAction>()
                        .le(PaperCorporateAction::getExDate, today)
                        .orderByAsc(PaperCorporateAction::getExDate)
                        .orderByAsc(PaperCorporateAction::getCreatedAt));
        int count = 0;
        for (PaperCorporateAction event : events) {
            if (event.getExDate() == null || event.getExDate().isAfter(today)) {
                continue;
            }
            PaperCorporateActionApply existing = applyMapper.selectOne(
                    new LambdaQueryWrapper<PaperCorporateActionApply>()
                            .eq(PaperCorporateActionApply::getEventId, event.getId())
                            .eq(PaperCorporateActionApply::getAccountId, account.getId())
                            .last("LIMIT 1"));
            if (existing != null) {
                continue;
            }
            PaperPosition pos = positionMapper.selectByAccountAndSymbolForUpdate(account.getId(), event.getSymbol());
            String status;
            Map<String, Object> detail = new LinkedHashMap<>();
            if (pos == null || pos.getQty() == null || pos.getQty() <= 0
                    || pos.getOpenedAt() == null
                    || pos.getOpenedAt().toLocalDate().isAfter(event.getExDate())) {
                status = "NO_POSITION";
                detail.put("reason", "除权日前未持有");
            } else {
                status = applyOne(account, pos, event, detail);
            }
            recordApply(event, account, status, detail);
            count++;
        }
        return count;
    }

    /** 对单个持仓应用事件，返回应用状态。 */
    private String applyOne(PaperAccount account, PaperPosition pos, PaperCorporateAction event,
                            Map<String, Object> detail) {
        BigDecimal oldQty = BigDecimal.valueOf(pos.getQty());
        BigDecimal oldCost = pos.getAvgCost() == null ? BigDecimal.ZERO : pos.getAvgCost();
        switch (event.getType()) {
            case PaperCorporateAction.TYPE_CASH_DIVIDEND -> {
                BigDecimal cashPerShare = nz(event.getCashPerShare());
                BigDecimal taxRate = taxRate(event);
                BigDecimal net = oldQty.multiply(cashPerShare)
                        .multiply(BigDecimal.ONE.subtract(taxRate)).setScale(4, RoundingMode.HALF_UP);
                if (net.compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal before = nz(account.getCash());
                    BigDecimal after = before.add(net).setScale(4, RoundingMode.HALF_UP);
                    account.setCash(after);
                    accountMapper.updateById(account);
                    cashLedger(account.getId(), "DIVIDEND", net, after, event, "现金分红税后入账");
                }
                detail.put("qty", pos.getQty());
                detail.put("cashPerShare", cashPerShare);
                detail.put("netCash", net);
                return "APPLIED";
            }
            case PaperCorporateAction.TYPE_STOCK_DIVIDEND -> {
                BigDecimal perShare = nz(event.getSharesPerShare());
                int add = perShare.multiply(oldQty).setScale(0, RoundingMode.DOWN).intValue();
                if (add <= 0) {
                    detail.put("reason", "送转股数为0");
                    return "SKIPPED";
                }
                int newQty = pos.getQty() + add;
                detail.put("oldQty", pos.getQty());
                detail.put("newQty", newQty);
                resizePosition(pos, oldQty, oldCost, newQty);
                positionMapper.updateById(pos);
                return "APPLIED";
            }
            case PaperCorporateAction.TYPE_SPLIT -> {
                BigDecimal ratio = nz(event.getSplitRatio());
                int newQty = ratio.multiply(oldQty).setScale(0, RoundingMode.HALF_UP).intValue();
                if (newQty <= 0) {
                    detail.put("reason", "拆股比例无效");
                    return "SKIPPED";
                }
                detail.put("oldQty", pos.getQty());
                detail.put("newQty", newQty);
                resizePosition(pos, oldQty, oldCost, newQty);
                positionMapper.updateById(pos);
                return "APPLIED";
            }
            case PaperCorporateAction.TYPE_RIGHTS -> {
                BigDecimal rightsRatio = nz(event.getRightsRatio());
                BigDecimal price = nz(event.getSubscriptionPrice());
                int rightsQty = rightsRatio.multiply(oldQty).setScale(0, RoundingMode.DOWN).intValue();
                if (rightsQty <= 0 || price.compareTo(BigDecimal.ZERO) <= 0) {
                    detail.put("reason", "配股数量或价格无效");
                    return "SKIPPED";
                }
                BigDecimal cost = price.multiply(BigDecimal.valueOf(rightsQty))
                        .setScale(4, RoundingMode.HALF_UP);
                BigDecimal before = nz(account.getCash());
                if (before.compareTo(cost) < 0) {
                    detail.put("rightsQty", rightsQty);
                    detail.put("cost", cost);
                    detail.put("cash", before);
                    detail.put("reason", "现金不足");
                    return "INSUFFICIENT_CASH";
                }
                BigDecimal after = before.subtract(cost).setScale(4, RoundingMode.HALF_UP);
                account.setCash(after);
                accountMapper.updateById(account);
                cashLedger(account.getId(), "RIGHTS_SUBSCRIPTION", cost.negate(), after, event, "配股认购扣款");
                int newQty = pos.getQty() + rightsQty;
                BigDecimal newCost = oldCost.multiply(oldQty).add(cost)
                        .divide(BigDecimal.valueOf(newQty), 4, RoundingMode.HALF_UP);
                pos.setQty(newQty);
                pos.setAvgCost(newCost);
                positionMapper.updateById(pos);
                detail.put("rightsQty", rightsQty);
                detail.put("cost", cost);
                detail.put("newQty", newQty);
                return "APPLIED";
            }
            default -> {
                detail.put("reason", "未知事件类型");
                return "SKIPPED";
            }
        }
    }

    /** 送转/拆股：总成本不变，股数与锁定数量同比例缩放。 */
    private static void resizePosition(PaperPosition pos, BigDecimal oldQty, BigDecimal oldCost, int newQty) {
        BigDecimal newQtyBd = BigDecimal.valueOf(newQty);
        pos.setQty(newQty);
        pos.setAvgCost(oldCost.multiply(oldQty).divide(newQtyBd, 4, RoundingMode.HALF_UP));
        int locked = pos.getLockedQty() == null ? 0 : pos.getLockedQty();
        if (locked > 0) {
            pos.setLockedQty(BigDecimal.valueOf(locked).multiply(newQtyBd)
                    .divide(oldQty, 0, RoundingMode.HALF_UP).intValue());
        }
    }

    private void cashLedger(String accountId, String bizType, BigDecimal amount, BigDecimal balanceAfter,
                            PaperCorporateAction event, String memo) {
        PaperCashLedger row = new PaperCashLedger();
        row.setId(UUID.randomUUID().toString().replace("-", ""));
        row.setAccountId(accountId);
        row.setBizType(bizType);
        row.setAmount(amount.setScale(4, RoundingMode.HALF_UP));
        row.setBalanceAfter(balanceAfter);
        row.setRefType("CORPORATE_ACTION");
        row.setRefId(event.getId());
        row.setSymbol(event.getSymbol());
        row.setMemo(memo);
        cashLedgerMapper.insert(row);
    }

    private void recordApply(PaperCorporateAction event, PaperAccount account, String status,
                             Map<String, Object> detail) {
        PaperCorporateActionApply apply = new PaperCorporateActionApply();
        apply.setId(UUID.randomUUID().toString().replace("-", ""));
        apply.setEventId(event.getId());
        apply.setAccountId(account.getId());
        apply.setSymbol(event.getSymbol());
        apply.setStatus(status);
        try {
            apply.setDetailsJson(objectMapper.writeValueAsString(detail));
        } catch (Exception e) {
            apply.setDetailsJson("{}");
        }
        applyMapper.insert(apply);
    }

    private static void validateEvent(String type, PaperCorporateActionRequest req) {
        if (req.getTaxRate() != null
                && (req.getTaxRate().compareTo(BigDecimal.ZERO) < 0
                || req.getTaxRate().compareTo(BigDecimal.ONE) > 0)) {
            throw new IllegalArgumentException("分红税率须在 0–1 之间");
        }
        switch (type) {
            case PaperCorporateAction.TYPE_CASH_DIVIDEND -> {
                if (req.getCashPerShare() == null || req.getCashPerShare().compareTo(BigDecimal.ZERO) <= 0) {
                    throw new IllegalArgumentException("每股现金分红必须大于 0");
                }
            }
            case PaperCorporateAction.TYPE_STOCK_DIVIDEND -> {
                if (req.getSharesPerShare() == null || req.getSharesPerShare().compareTo(BigDecimal.ZERO) <= 0) {
                    throw new IllegalArgumentException("每股送转股数必须大于 0");
                }
            }
            case PaperCorporateAction.TYPE_SPLIT -> {
                if (req.getSplitRatio() == null || req.getSplitRatio().compareTo(BigDecimal.ZERO) <= 0) {
                    throw new IllegalArgumentException("拆股比例必须大于 0");
                }
            }
            case PaperCorporateAction.TYPE_RIGHTS -> {
                if (req.getRightsRatio() == null || req.getRightsRatio().compareTo(BigDecimal.ZERO) <= 0
                        || req.getSubscriptionPrice() == null
                        || req.getSubscriptionPrice().compareTo(BigDecimal.ZERO) <= 0) {
                    throw new IllegalArgumentException("配股比例与配股价必须大于 0");
                }
            }
            default -> throw new IllegalArgumentException("公司行为类型仅支持 CASH_DIVIDEND / STOCK_DIVIDEND / SPLIT / RIGHTS");
        }
    }

    private PaperCorporateActionVO toVo(PaperCorporateAction e, boolean applied) {
        PaperCorporateActionVO vo = new PaperCorporateActionVO();
        vo.setId(e.getId());
        vo.setSymbol(e.getSymbol());
        vo.setMarket(e.getMarket());
        vo.setExDate(e.getExDate() == null ? null : e.getExDate().toString());
        vo.setType(e.getType());
        vo.setCashPerShare(e.getCashPerShare());
        vo.setTaxRate(e.getTaxRate());
        vo.setSharesPerShare(e.getSharesPerShare());
        vo.setSplitRatio(e.getSplitRatio());
        vo.setRightsRatio(e.getRightsRatio());
        vo.setSubscriptionPrice(e.getSubscriptionPrice());
        vo.setNote(e.getNote());
        vo.setApplied(applied);
        if (e.getCreatedAt() != null) {
            vo.setCreatedAt(e.getCreatedAt().format(TS));
        }
        return vo;
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static BigDecimal taxRate(PaperCorporateAction event) {
        BigDecimal r = nz(event.getTaxRate());
        if (r.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        return r.compareTo(BigDecimal.ONE) > 0 ? BigDecimal.ONE : r;
    }

    private static String clip(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
