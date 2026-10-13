package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wms.common.BizException;
import com.wms.common.PageResult;
import com.wms.common.StockOutStatus;
import com.wms.dto.StockOutAuditReq;
import com.wms.dto.StockOutItemReq;
import com.wms.dto.StockOutSaveReq;
import com.wms.entity.Goods;
import com.wms.entity.Inventory;
import com.wms.entity.StockOut;
import com.wms.entity.StockOutItem;
import com.wms.mapper.GoodsMapper;
import com.wms.mapper.InventoryMapper;
import com.wms.mapper.StockOutItemMapper;
import com.wms.mapper.StockOutMapper;
import com.wms.tenant.TenantContext;
import com.wms.util.BizNoGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 出库单 Service —— 库存扣减的唯一入口（D-001，项目最核心约束）
 *
 * <p><b>与入库单对称的状态机：</b>
 * <pre>
 *   草稿(0) --提交--> 待审核(1) --通过--> 已审核(2) --执行出库--> 已完成(3)
 *                          |--驳回--> 草稿(0)
 * </pre>
 *
 * <p><b>设计要点（面试重点）：</b>
 * <ul>
 *   <li><b>唯一扣减入口</b>：execute 调 {@link InventoryService#deduct} 扣库存 + 写流水，
 *       本类不直接改 inventory.quantity。整个项目只有这里能减库存（D-001）。</li>
 *   <li><b>库存不足整单拦截 + 返回缺货明细</b>（验收点）：execute 前先<b>预检</b>每行明细的
 *       可用库存是否足够（该仓库下该商品所有库位可用量之和），任一不足就抛异常并带缺货清单，
 *       <b>不落任何库存变更</b>（保证"要么全出，要么全不出"，避免部分出库造成的数据异常）。</li>
 *   <li><b>出库目标库位</b>：一期明细无 location_id，从该仓库下"该商品有可用库存的第一个库位"扣。</li>
 *   <li><b>商品归属校验</b>：出库 SKU 必须属于当前租户。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockOutService {

    private final StockOutMapper stockOutMapper;
    private final StockOutItemMapper stockOutItemMapper;
    private final GoodsMapper goodsMapper;
    private final InventoryMapper inventoryMapper;
    private final InventoryService inventoryService;

    // ==================== 1. 创建草稿 ====================

    @Transactional
    public Long create(StockOutSaveReq req, Long operatorId) {
        validateType(req.getType());
        return createDraft(req.getWarehouseId(), req.getType(), req.getRemark(),
                req.getItems(), operatorId);
    }

    /**
     * 创建出库单草稿（D-002：拣货完成时自动生成出库单，保留审核关卡）。
     * 被 {@link PickingService#complete} 调用，也作为 create 的内部实现。
     */
    @Transactional
    public Long createDraft(Long warehouseId, String type, String remark,
                            List<StockOutItemReq> items, Long operatorId) {
        StockOut so = new StockOut();
        so.setTenantId(TenantContext.getRequiredTenantId());
        // 单号唯一性兜底：序号跨重启会归零，冲突时自动递增重试（防 DuplicateKeyException）
        // countByOutNo 忽略租户拦截，因单号全局唯一（跨租户查重，防跨租户撞号）
        so.setOutNo(BizNoGenerator.generateUnique("OUT", no ->
                stockOutMapper.countByOutNo(no) > 0));
        so.setWarehouseId(warehouseId);
        so.setType(type);
        so.setStatus(StockOutStatus.DRAFT.getCode());
        so.setOperatorId(operatorId);
        so.setRemark(remark);
        stockOutMapper.insert(so);

        for (StockOutItemReq itemReq : items) {
            StockOutItem item = new StockOutItem();
            item.setTenantId(so.getTenantId());
            item.setStockOutId(so.getId());
            item.setGoodsId(itemReq.getGoodsId());
            item.setQuantity(itemReq.getQuantity());
            item.setRemark(itemReq.getRemark());
            stockOutItemMapper.insert(item);
        }
        return so.getId();
    }

    // ==================== 2. 提交 ====================

    @Transactional
    public void submit(Long id, Long operatorId) {
        StockOut so = getOwned(id);
        checkTransit(so, StockOutStatus.PENDING);
        if (countItems(id) == 0) {
            throw new BizException(400, "出库单没有明细，无法提交");
        }
        so.setStatus(StockOutStatus.PENDING.getCode());
        stockOutMapper.updateById(so);
    }

    // ==================== 3. 审核 ====================

    @Transactional
    public void audit(StockOutAuditReq req, Long auditorId) {
        StockOut so = getOwned(req.getId());
        if (req.getApprove()) {
            checkTransit(so, StockOutStatus.APPROVED);
            so.setStatus(StockOutStatus.APPROVED.getCode());
            so.setAuditorId(auditorId);
            so.setAuditTime(LocalDateTime.now());
        } else {
            checkTransit(so, StockOutStatus.DRAFT);
            so.setStatus(StockOutStatus.DRAFT.getCode());
            so.setAuditorId(auditorId);
            so.setAuditTime(LocalDateTime.now());
            String originRemark = so.getRemark();
            String rejectNote = "【驳回】" + (req.getRemark() == null ? "" : req.getRemark());
            so.setRemark(originRemark == null ? rejectNote : originRemark + " " + rejectNote);
        }
        stockOutMapper.updateById(so);
    }

    // ==================== 4. 执行出库（唯一扣减入口）====================

    /**
     * 执行出库：APPROVED -> DONE，调用 InventoryService.deduct 扣库存。
     *
     * <p>步骤：预检(整单库存是否足够) → 逐明细 deduct → 置已完成。
     * 任一明细库存不足，整单拦截并抛缺货明细，不落任何库存变更。
     *
     * @return 出库明细条数
     */
    @Transactional
    public int execute(Long id, Long operatorId) {
        StockOut so = getOwned(id);
        checkTransit(so, StockOutStatus.DONE);

        List<StockOutItem> items = listItems(id);
        if (items.isEmpty()) {
            throw new BizException(400, "出库单没有明细，无法出库");
        }

        // 【验收点】预检：整单库存是否足够。任一不足，整单拦截并返回缺货明细。
        Map<Long, String> shortage = preCheckStock(so.getWarehouseId(), items);
        if (!shortage.isEmpty()) {
            StringBuilder sb = new StringBuilder("库存不足，缺货明细: ");
            shortage.forEach((goodsId, msg) -> sb.append(goodsId).append("=").append(msg).append("; "));
            throw new BizException(400, sb.toString());
        }

        // 逐明细扣减：跨库位拆分（W3 修复）
        // 原实现只从"第一个有库存的库位"扣，商品分散在多个库位时会假性失败
        // （预检按仓库总量判断为足够，单库位却不够）。现按库位逐个扣满需求。
        for (StockOutItem item : items) {
            Goods goods = goodsMapper.selectById(item.getGoodsId());
            if (goods == null) {
                throw new BizException(400, "商品不存在: " + item.getGoodsId());
            }
            inventoryService.deductAcrossLocations(so.getWarehouseId(), item.getGoodsId(),
                    item.getQuantity(), so.getOutNo(), operatorId,
                    "出库单 " + so.getOutNo() + " 出库");
        }

        so.setStatus(StockOutStatus.DONE.getCode());
        stockOutMapper.updateById(so);
        return items.size();
    }

    // ==================== 5. 分页 / 详情 ====================

    public PageResult<StockOut> page(Integer pageNum, Integer pageSize, String outNo,
                                     String type, Integer status) {
        LambdaQueryWrapper<StockOut> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(outNo)) {
            wrapper.like(StockOut::getOutNo, outNo);
        }
        if (StringUtils.hasText(type)) {
            wrapper.eq(StockOut::getType, type);
        }
        if (status != null) {
            wrapper.eq(StockOut::getStatus, status);
        }
        wrapper.orderByDesc(StockOut::getCreateTime);

        IPage<StockOut> page = stockOutMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getTotal(), page.getRecords());
    }

    public Map<String, Object> detail(Long id) {
        StockOut so = getOwned(id);
        Map<String, Object> result = new HashMap<>();
        result.put("header", so);
        result.put("items", listItems(id));
        return result;
    }

    // ==================== 内部方法 ====================

    /**
     * 【核心】预检整单库存：遍历每行明细，汇总该仓库下该商品所有库位的可用量，
     * 若可用量 < 需求量则记录缺货明细。
     *
     * @return 缺货 map（goodsId -> "需求X 可用Y"），为空表示库存足够
     */
    private Map<Long, String> preCheckStock(Long warehouseId, List<StockOutItem> items) {
        Map<Long, String> shortage = new HashMap<>();
        for (StockOutItem item : items) {
            int available = sumAvailable(warehouseId, item.getGoodsId());
            if (available < item.getQuantity()) {
                shortage.put(item.getGoodsId(),
                        "需求" + item.getQuantity() + "可用" + available);
            }
        }
        return shortage;
    }

    /**
     * 汇总某仓库下某商品的可用库存（quantity - frozen_quantity）之和。
     * 拦截器自动拼 tenant_id，天然只统计当前租户。
     */
    private int sumAvailable(Long warehouseId, Long goodsId) {
        List<Inventory> list = inventoryMapper.selectList(new LambdaQueryWrapper<Inventory>()
                .eq(Inventory::getWarehouseId, warehouseId)
                .eq(Inventory::getGoodsId, goodsId));
        int sum = 0;
        for (Inventory inv : list) {
            sum += (inv.getQuantity() - inv.getFrozenQuantity());
        }
        return sum;
    }

    /**
     * 找到该仓库下"该商品有可用库存"的第一个库位。
     *
     * <p>注意：出库扣减已改走 {@link InventoryService#deductAcrossLocations}（跨库位拆分），
     * 本方法仅作为需要单库位定位时的辅助手段保留。
     */
    private Long resolveLocationWithStock(Long warehouseId, Long goodsId) {
        List<Inventory> list = inventoryMapper.selectList(new LambdaQueryWrapper<Inventory>()
                .eq(Inventory::getWarehouseId, warehouseId)
                .eq(Inventory::getGoodsId, goodsId)
                .orderByAsc(Inventory::getId));
        for (Inventory inv : list) {
            if (inv.getQuantity() - inv.getFrozenQuantity() > 0) {
                return inv.getLocationId();
            }
        }
        throw new BizException(400, "商品 " + goodsId + " 在仓库下无可用库存");
    }

    private StockOut getOwned(Long id) {
        StockOut so = stockOutMapper.selectById(id);
        if (so == null) {
            throw new BizException(404, "出库单不存在");
        }
        return so;
    }

    private void checkTransit(StockOut so, StockOutStatus target) {
        StockOutStatus cur = StockOutStatus.fromCode(so.getStatus());
        if (!cur.canTransitTo(target)) {
            throw new BizException(400,
                    "出库单状态不允许从[" + cur.getDesc() + "]变更为[" + target.getDesc() + "]");
        }
    }

    private long countItems(Long stockOutId) {
        return stockOutItemMapper.selectCount(new LambdaQueryWrapper<StockOutItem>()
                .eq(StockOutItem::getStockOutId, stockOutId));
    }

    private List<StockOutItem> listItems(Long stockOutId) {
        return stockOutItemMapper.selectList(new LambdaQueryWrapper<StockOutItem>()
                .eq(StockOutItem::getStockOutId, stockOutId)
                .orderByAsc(StockOutItem::getId));
    }

    /**
     * 校验出库类型枚举（D-012）
     */
    private void validateType(String type) {
        List<String> valid = Arrays.asList("SALES", "PICK", "DAMAGE", "TRANSFER");
        if (!valid.contains(type)) {
            throw new BizException(400, "非法的出库类型: " + type
                    + "，可选 SALES/PICK/DAMAGE/TRANSFER");
        }
    }
}
