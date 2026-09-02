package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wms.common.BizException;
import com.wms.common.OrderStatus;
import com.wms.common.PageResult;
import com.wms.common.PickingStatus;
import com.wms.dto.StockOutItemReq;
import com.wms.entity.*;
import com.wms.mapper.*;
import com.wms.tenant.TenantContext;
import com.wms.util.BizNoGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 拣货单 Service —— F15 拣货 + 自动生成出库单（D-002 链路核心）
 *
 * <p><b>订单 → 拣货 → 出库 链路（D-002 + D-010 方案A 按订单1:1）：</b>
 * <pre>
 *   订单(待拣货) --生成拣货单+freeze冻结--> 拣货单(待拣货) 订单->拣货中
 *       --完成拣货+unfreeze解冻+生成出库单草稿--> 拣货单(已完成) 订单->已拣货
 *           --出库单审核/执行--> 库存真正扣减(quantity)
 * </pre>
 *
 * <p><b>库存操作原则（D-001）：</b>
 * <ul>
 *   <li>生成拣货单：调 {@link InventoryService#freeze}，只改 frozen_quantity（占用库存防超卖）。</li>
 *   <li>完成拣货：调 {@link InventoryService#unfreeze} 释放冻结（货已实际拣出），
 *       同时调 {@link StockOutService#createDraft} 自动生成出库单草稿（D-002，保留审核关卡）。</li>
 *   <li>真正扣减 quantity 由出库单 execute 完成（D-001 唯一扣减入口）。</li>
 * </ul>
 *
 * <p>batch_no（波次号）一期恒为 NULL（D-010 扩展预留）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PickingService {

    private final PickingMapper pickingMapper;
    private final PickingItemMapper pickingItemMapper;
    private final WmsOrderMapper wmsOrderMapper;
    private final WmsOrderItemMapper wmsOrderItemMapper;
    private final InventoryMapper inventoryMapper;
    private final InventoryService inventoryService;
    private final StockOutService stockOutService;
    private final WmsOrderService wmsOrderService;
    private final LocationMapper locationMapper;

    // ==================== 1. 生成拣货单 ====================

    /**
     * 为指定订单生成拣货单（D-010 方案A：订单与拣货单 1:1）。
     * 步骤：订单状态校验 → 取订单明细 → freeze 冻结库存 → 生成拣货单+明细 → 订单状态->拣货中。
     *
     * @return 拣货单 ID
     */
    @Transactional
    public Long createPickingForOrder(Long orderId, Long operatorId) {
        WmsOrder order = getOrder(orderId);
        // 只有待拣货订单能生成拣货单
        if (order.getStatus() != OrderStatus.WAIT_PICK.getCode()) {
            throw new BizException(400, "订单状态不是[待拣货]，无法生成拣货单");
        }

        List<WmsOrderItem> orderItems = wmsOrderItemMapper.selectList(
                new LambdaQueryWrapper<WmsOrderItem>()
                        .eq(WmsOrderItem::getOrderId, orderId));
        if (orderItems.isEmpty()) {
            throw new BizException(400, "订单没有明细，无法生成拣货单");
        }

        // 拣货单头
        Picking picking = new Picking();
        picking.setTenantId(order.getTenantId());
        picking.setPickNo(BizNoGenerator.generateUnique("PK", no ->
                pickingMapper.countByPickNo(no) > 0));
        picking.setWarehouseId(order.getWarehouseId());
        picking.setBatchNo(null); // D-010: 一期恒 NULL
        picking.setStatus(PickingStatus.WAIT.getCode());
        picking.setOperatorId(operatorId);
        pickingMapper.insert(picking);

        // 逐明细：freeze 冻结库存 + 生成拣货明细
        for (WmsOrderItem oi : orderItems) {
            Long locationId = resolveLocation(order.getWarehouseId(), oi.getGoodsId());
            // D-001: 冻结只改 frozen_quantity
            inventoryService.freeze(order.getWarehouseId(), locationId, oi.getGoodsId(),
                    oi.getQuantity(), picking.getPickNo(), operatorId,
                    "拣货单 " + picking.getPickNo() + " 冻结");

            PickingItem pi = new PickingItem();
            pi.setTenantId(order.getTenantId());
            pi.setPickingId(picking.getId());
            pi.setOrderId(orderId);
            pi.setGoodsId(oi.getGoodsId());
            pi.setLocationId(locationId);
            pi.setQuantity(oi.getQuantity());
            pi.setPickedQty(0);
            pickingItemMapper.insert(pi);
        }

        // 订单状态 -> 拣货中
        wmsOrderService.updateStatus(orderId, OrderStatus.PICKING);
        return picking.getId();
    }

    // ==================== 2. 开始拣货 ====================

    /**
     * 开始拣货：WAIT -> PICKING
     */
    @Transactional
    public void start(Long id, Long operatorId) {
        Picking picking = getOwned(id);
        checkTransit(picking, PickingStatus.PICKING);
        picking.setStatus(PickingStatus.PICKING.getCode());
        pickingMapper.updateById(picking);
    }

    // ==================== 3. 完成拣货 ====================

    /**
     * 完成拣货：PICKING -> DONE。
     * 关键动作（D-002）：unfreeze 解冻（货已实际拣出） + 自动生成出库单草稿 + 订单状态->已拣货。
     * 三者同事务，保证链路闭合。
     */
    @Transactional
    public int complete(Long id, Long operatorId) {
        Picking picking = getOwned(id);
        checkTransit(picking, PickingStatus.DONE);

        List<PickingItem> items = listItems(id);
        if (items.isEmpty()) {
            throw new BizException(400, "拣货单没有明细，无法完成");
        }

        // 1) 解冻冻结库存（D-001: 只改 frozen_quantity）
        for (PickingItem pi : items) {
            inventoryService.unfreeze(picking.getWarehouseId(), pi.getLocationId(),
                    pi.getGoodsId(), pi.getQuantity(), picking.getPickNo(), operatorId,
                    "拣货单 " + picking.getPickNo() + " 完成解冻");
        }

        // 2) 自动生成出库单草稿（D-002：保留审核关卡，不直接扣库存）
        Long orderId = items.get(0).getOrderId();
        List<StockOutItemReq> outItems = new ArrayList<>();
        for (PickingItem pi : items) {
            StockOutItemReq itemReq = new StockOutItemReq();
            itemReq.setGoodsId(pi.getGoodsId());
            itemReq.setQuantity(pi.getQuantity());
            itemReq.setRemark("拣货单 " + picking.getPickNo());
            outItems.add(itemReq);
        }
        stockOutService.createDraft(picking.getWarehouseId(), "SALES",
                "拣货单 " + picking.getPickNo() + " 自动生成", outItems, operatorId);

        // 3) 拣货单状态 + 订单状态联动
        picking.setStatus(PickingStatus.DONE.getCode());
        picking.setFinishTime(LocalDateTime.now());
        pickingMapper.updateById(picking);
        wmsOrderService.updateStatus(orderId, OrderStatus.PICKED);

        return items.size();
    }

    // ==================== 4. 分页 / 详情 ====================

    public PageResult<Picking> page(Integer pageNum, Integer pageSize, String pickNo, Integer status) {
        LambdaQueryWrapper<Picking> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(pickNo)) {
            wrapper.like(Picking::getPickNo, pickNo);
        }
        if (status != null) {
            wrapper.eq(Picking::getStatus, status);
        }
        wrapper.orderByDesc(Picking::getCreateTime);

        IPage<Picking> page = pickingMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getTotal(), page.getRecords());
    }

    public Map<String, Object> detail(Long id) {
        Picking picking = getOwned(id);
        Map<String, Object> result = new HashMap<>();
        result.put("header", picking);
        result.put("items", listItems(id));
        return result;
    }

    // ==================== 5. 波次拣货（二期 STEP-15） ====================

    /**
     * 创建波次：将同一仓库的多个「待拣货」拣货单聚合成一个波次。
     * 复用 D-010 预留的 batch_no 字段（不新增波次表），生成同一波次号 WV + yyyyMMdd + 序号。
     * 返回波次号 + 路径规划（按库位坐标最近邻贪心排序）。
     */
    @Transactional
    public Map<String, Object> createWave(Long warehouseId, List<Long> pickingIds, Long operatorId) {
        if (pickingIds == null || pickingIds.isEmpty()) {
            throw new BizException(400, "请至少选择一个拣货单");
        }
        Long tenantId = TenantContext.getTenantId();
        List<Picking> pickings = pickingMapper.selectList(new LambdaQueryWrapper<Picking>()
                .in(Picking::getId, pickingIds)
                .eq(Picking::getTenantId, tenantId));
        if (pickings.size() != pickingIds.size()) {
            throw new BizException(400, "存在不属于当前租户的拣货单");
        }
        for (Picking p : pickings) {
            if (!Objects.equals(p.getWarehouseId(), warehouseId)) {
                throw new BizException(400, "波次只能聚合同一仓库的拣货单");
            }
            if (p.getStatus() != PickingStatus.WAIT.getCode()) {
                throw new BizException(400, "只有[待拣货]状态的拣货单才能加入波次：" + p.getPickNo());
            }
        }

        String waveNo = BizNoGenerator.generateUnique("WV",
                no -> pickingMapper.selectCount(new LambdaQueryWrapper<Picking>().eq(Picking::getBatchNo, no)) > 0);

        // 批量写入波次号（限定待拣货状态，防止并发已被开始拣货的单据被误改）
        Picking upd = new Picking();
        upd.setBatchNo(waveNo);
        pickingMapper.update(upd, new LambdaQueryWrapper<Picking>()
                .in(Picking::getId, pickingIds)
                .eq(Picking::getTenantId, tenantId)
                .eq(Picking::getStatus, PickingStatus.WAIT.getCode()));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("waveNo", waveNo);
        result.put("pickingCount", pickings.size());
        result.put("path", wavePath(waveNo));
        return result;
    }

    /**
     * 波次路径规划：以仓库入口 (0,0) 为起点，按库位坐标最近邻贪心排序，
     * 返回建议行走顺序（每个库位附带来该库位的所有拣货明细）。
     * 读操作，标注 readOnly。
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> wavePath(String batchNo) {
        List<Picking> pickings = pickingMapper.selectList(new LambdaQueryWrapper<Picking>()
                .eq(Picking::getBatchNo, batchNo)
                .eq(Picking::getTenantId, TenantContext.getTenantId()));
        if (pickings.isEmpty()) {
            throw new BizException(404, "波次不存在或不属于当前租户");
        }

        List<Long> pickingIds = pickings.stream().map(Picking::getId).collect(Collectors.toList());
        List<PickingItem> items = pickingItemMapper.selectList(new LambdaQueryWrapper<PickingItem>()
                .in(PickingItem::getPickingId, pickingIds));

        Map<Long, Picking> pickingMap = pickings.stream()
                .collect(Collectors.toMap(Picking::getId, Function.identity()));
        Map<Long, List<PickingItem>> byLoc = items.stream()
                .collect(Collectors.groupingBy(PickingItem::getLocationId));

        Set<Long> locIds = items.stream().map(PickingItem::getLocationId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Location> locMap = locationMapper.selectBatchIds(locIds).stream()
                .collect(Collectors.toMap(Location::getId, Function.identity()));

        List<Location> remaining = new ArrayList<>(locMap.values());
        List<Map<String, Object>> path = new ArrayList<>();
        int curX = 0, curY = 0, step = 1;
        while (!remaining.isEmpty()) {
            final int fx = curX, fy = curY;
            Location next = remaining.stream()
                    .min(Comparator.comparingInt(l -> distance(l.getCoorX(), l.getCoorY(), fx, fy)))
                    .orElseThrow();
            remaining.remove(next);
            curX = next.getCoorX() == null ? 0 : next.getCoorX();
            curY = next.getCoorY() == null ? 0 : next.getCoorY();

            List<Map<String, Object>> detail = byLoc.getOrDefault(next.getId(), Collections.emptyList())
                    .stream().map(pi -> {
                        Map<String, Object> d = new LinkedHashMap<>();
                        d.put("pickingId", pi.getPickingId());
                        d.put("pickNo", pickingMap.get(pi.getPickingId()).getPickNo());
                        d.put("goodsId", pi.getGoodsId());
                        d.put("quantity", pi.getQuantity());
                        return d;
                    }).collect(Collectors.toList());

            Map<String, Object> node = new LinkedHashMap<>();
            node.put("step", step++);
            node.put("locationId", next.getId());
            node.put("locationCode", next.getLocationCode());
            node.put("coorX", next.getCoorX());
            node.put("coorY", next.getCoorY());
            node.put("items", detail);
            path.add(node);
        }
        return path;
    }

    private int distance(Integer x1, Integer y1, int x2, int y2) {
        int dx = (x1 == null ? 0 : x1) - x2;
        int dy = (y1 == null ? 0 : y1) - y2;
        return dx * dx + dy * dy;
    }

    // ==================== 内部方法 ====================

    private Picking getOwned(Long id) {
        Picking picking = pickingMapper.selectById(id);
        if (picking == null) {
            throw new BizException(404, "拣货单不存在");
        }
        return picking;
    }

    private WmsOrder getOrder(Long id) {
        WmsOrder order = wmsOrderMapper.selectById(id);
        if (order == null) {
            throw new BizException(404, "订单不存在");
        }
        return order;
    }

    private void checkTransit(Picking picking, PickingStatus target) {
        PickingStatus cur = PickingStatus.fromCode(picking.getStatus());
        if (!cur.canTransitTo(target)) {
            throw new BizException(400,
                    "拣货单状态不允许从[" + cur.getDesc() + "]变更为[" + target.getDesc() + "]");
        }
    }

    private List<PickingItem> listItems(Long pickingId) {
        return pickingItemMapper.selectList(new LambdaQueryWrapper<PickingItem>()
                .eq(PickingItem::getPickingId, pickingId)
                .orderByAsc(PickingItem::getId));
    }

    /**
     * 定位拣货库位：找该仓库下该商品有可用库存的第一个库位。
     * 冻结会校验可用量（freezeStock 用 quantity - frozen_quantity >= qty），
     * 若该商品无库存记录则抛异常。
     */
    private Long resolveLocation(Long warehouseId, Long goodsId) {
        List<Inventory> list = inventoryMapper.selectList(new LambdaQueryWrapper<Inventory>()
                .eq(Inventory::getWarehouseId, warehouseId)
                .eq(Inventory::getGoodsId, goodsId)
                .orderByAsc(Inventory::getId));
        for (Inventory inv : list) {
            if (inv.getQuantity() - inv.getFrozenQuantity() > 0) {
                return inv.getLocationId();
            }
        }
        throw new BizException(400, "商品 " + goodsId + " 在仓库下无可用库存，无法拣货");
    }
}
