package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wms.common.BizException;
import com.wms.common.PageResult;
import com.wms.common.Result;
import com.wms.common.StockInStatus;
import com.wms.dto.StockInAuditReq;
import com.wms.dto.StockInItemReq;
import com.wms.dto.StockInSaveReq;
import com.wms.entity.Goods;
import com.wms.entity.Location;
import com.wms.entity.StockIn;
import com.wms.entity.StockInItem;
import com.wms.mapper.GoodsMapper;
import com.wms.mapper.LocationMapper;
import com.wms.mapper.StockInItemMapper;
import com.wms.mapper.StockInMapper;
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
import java.util.stream.Collectors;

/**
 * 入库单 Service —— 实现 F11 状态机
 *
 * <p><b>状态机（核心）：</b>
 * <pre>
 *   草稿(0) --提交--> 待审核(1) --通过--> 已审核(2) --执行入库--> 已完成(3)
 *                           |--驳回--> 草稿(0)
 * </pre>
 *
 * <p><b>设计要点：</b>
 * <ul>
 *   <li><b>状态转换校验（面试亮点）</b>：每个动作先检查当前状态能否跳到目标状态，
 *       用 {@link StockInStatus#canTransitTo} 显式拦截非法跳转（如草稿直接"执行入库"）。</li>
 *   <li><b>入库唯一入口复用</b>：执行入库调用 {@link InventoryService#add}，
 *       库存增加 + 流水写入都在那里完成，本类不碰 inventory 表（符合 D-001）。</li>
 *   <li><b>入库目标库位</b>：一期明细表没有 location_id，入库默认进仓库的<b>收货区库位</b>
 *       (location.type=1)；若仓库没有收货区，则用该仓库第一个库位兜底。</li>
 *   <li><b>商品归属校验</b>：执行入库前校验每个 goodsId 都属于当前租户，防止"别的租户的 SKU 混进本租户库存"。</li>
 *   <li><b>事务</b>：改单状态 + 多行加库存 + 写流水包在同一事务。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockInService {

    private final StockInMapper stockInMapper;
    private final StockInItemMapper stockInItemMapper;
    private final GoodsMapper goodsMapper;
    private final LocationMapper locationMapper;
    private final InventoryService inventoryService;

    // ==================== 1. 创建草稿 ====================

    /**
     * 创建入库单草稿（单头 + 明细一起落库）
     * 状态初始为 DRAFT(0)。source 校验 + 生成单号。
     */
    @Transactional
    public Long create(StockInSaveReq req, Long operatorId) {
        // 校验来源枚举
        validateSource(req.getSource(), req.getRemark());

        StockIn si = new StockIn();
        si.setTenantId(TenantContext.getRequiredTenantId());
        si.setInNo(BizNoGenerator.generateUnique("IN", no ->
                stockInMapper.countByInNo(no) > 0));
        si.setWarehouseId(req.getWarehouseId());
        si.setSource(req.getSource());
        si.setStatus(StockInStatus.DRAFT.getCode());
        si.setOperatorId(operatorId);
        si.setRemark(req.getRemark());
        stockInMapper.insert(si);

        // 批量插入明细
        for (StockInItemReq itemReq : req.getItems()) {
            StockInItem item = new StockInItem();
            item.setTenantId(si.getTenantId());
            item.setStockInId(si.getId());
            item.setGoodsId(itemReq.getGoodsId());
            item.setQuantity(itemReq.getQuantity());
            item.setRemark(itemReq.getRemark());
            stockInItemMapper.insert(item);
        }
        return si.getId();
    }

    // ==================== 2. 提交 ====================

    /**
     * 提交草稿：DRAFT -> PENDING
     * 提交后不可再编辑（二期可加"撤回"），进入审核流。
     */
    @Transactional
    public void submit(Long id, Long operatorId) {
        StockIn si = getOwned(id);
        checkTransit(si, StockInStatus.PENDING);
        // 校验：待审核的单必须有明细
        if (countItems(id) == 0) {
            throw new BizException(400, "入库单没有明细，无法提交");
        }
        si.setStatus(StockInStatus.PENDING.getCode());
        stockInMapper.updateById(si);
    }

    // ==================== 3. 审核 ====================

    /**
     * 审核：PENDING -> APPROVED(通过) 或 PENDING -> DRAFT(驳回)
     * 通过：记审核人/审核时间。驳回：状态回草稿，remark 记录驳回原因。
     */
    @Transactional
    public void audit(StockInAuditReq req, Long auditorId) {
        StockIn si = getOwned(req.getId());
        if (req.getApprove()) {
            checkTransit(si, StockInStatus.APPROVED);
            si.setStatus(StockInStatus.APPROVED.getCode());
            si.setAuditorId(auditorId);
            si.setAuditTime(LocalDateTime.now());
        } else {
            checkTransit(si, StockInStatus.DRAFT);
            si.setStatus(StockInStatus.DRAFT.getCode());
            si.setAuditorId(auditorId);
            si.setAuditTime(LocalDateTime.now());
            // 驳回原因拼到 remark（保留原备注）
            String originRemark = si.getRemark();
            String rejectNote = "【驳回】" + (req.getRemark() == null ? "" : req.getRemark());
            si.setRemark(originRemark == null ? rejectNote : originRemark + " " + rejectNote);
        }
        stockInMapper.updateById(si);
    }

    // ==================== 4. 执行入库 ====================

    /**
     * 执行入库：APPROVED -> DONE，调用 InventoryService.add 逐明细加库存。
     *
     * <p>这是 F11 状态机的最终落库动作，也是「复用库存唯一入口」的关键一步：
     * 本方法只负责"把已审核的单据落地成库存"，库存变动全走 InventoryService.add。
     *
     * @return 入库明细条数
     */
    @Transactional
    public int execute(Long id, Long operatorId) {
        StockIn si = getOwned(id);
        checkTransit(si, StockInStatus.DONE);

        // 明细行
        List<StockInItem> items = listItems(id);
        if (items.isEmpty()) {
            throw new BizException(400, "入库单没有明细，无法入库");
        }

        // 目标库位：优先收货区，否则仓库第一个库位
        Long targetLocationId = resolveTargetLocation(si.getWarehouseId());

        // 逐明细校验商品归属 + 增加库存
        for (StockInItem item : items) {
            // 校验商品属于当前租户
            Goods goods = goodsMapper.selectById(item.getGoodsId());
            if (goods == null) {
                throw new BizException(400, "商品不存在: " + item.getGoodsId());
            }
            // 加库存 + 写流水（IN），refNo 用入库单号
            inventoryService.add(si.getWarehouseId(), targetLocationId, item.getGoodsId(),
                    item.getQuantity(), si.getInNo(), operatorId,
                    "入库单 " + si.getInNo() + " 入库");
        }

        // 全部成功才置为完成
        si.setStatus(StockInStatus.DONE.getCode());
        stockInMapper.updateById(si);
        return items.size();
    }

    // ==================== 5. 分页 / 详情 ====================

    /**
     * 分页查询（按单号/来源/状态过滤），不带明细（明细在详情接口取）
     */
    public PageResult<StockIn> page(Integer pageNum, Integer pageSize, String inNo,
                                    String source, Integer status) {
        LambdaQueryWrapper<StockIn> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(inNo)) {
            wrapper.like(StockIn::getInNo, inNo);
        }
        if (StringUtils.hasText(source)) {
            wrapper.eq(StockIn::getSource, source);
        }
        if (status != null) {
            wrapper.eq(StockIn::getStatus, status);
        }
        wrapper.orderByDesc(StockIn::getCreateTime);

        IPage<StockIn> page = stockInMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getTotal(), page.getRecords());
    }

    /**
     * 详情：主单 + 明细列表，组装返回。
     */
    public Map<String, Object> detail(Long id) {
        StockIn si = getOwned(id);
        Map<String, Object> result = new HashMap<>();
        result.put("header", si);
        result.put("items", listItems(id));
        return result;
    }

    // ==================== 内部方法 ====================

    /**
     * 查当前租户下的入库单，不存在或不属于当前租户就抛 404。
     * 注意：拦截器已自动拼 tenant_id，所以 selectById 天然只查当前租户。
     */
    private StockIn getOwned(Long id) {
        StockIn si = stockInMapper.selectById(id);
        if (si == null) {
            throw new BizException(404, "入库单不存在");
        }
        return si;
    }

    private void checkTransit(StockIn si, StockInStatus target) {
        StockInStatus cur = StockInStatus.fromCode(si.getStatus());
        if (!cur.canTransitTo(target)) {
            throw new BizException(400,
                    "入库单状态不允许从[" + cur.getDesc() + "]变更为[" + target.getDesc() + "]");
        }
    }

    private long countItems(Long stockInId) {
        return stockInItemMapper.selectCount(new LambdaQueryWrapper<StockInItem>()
                .eq(StockInItem::getStockInId, stockInId));
    }

    private List<StockInItem> listItems(Long stockInId) {
        return stockInItemMapper.selectList(new LambdaQueryWrapper<StockInItem>()
                .eq(StockInItem::getStockInId, stockInId)
                .orderByAsc(StockInItem::getId));
    }

    /**
     * 校验来源枚举 + source=OTHER 时必填备注
     */
    private void validateSource(String source, String remark) {
        List<String> valid = Arrays.asList("PURCHASE", "RETURN", "TRANSFER", "OTHER");
        if (!valid.contains(source)) {
            throw new BizException(400, "非法的入库来源: " + source
                    + "，可选 PURCHASE/RETURN/TRANSFER/OTHER");
        }
        if ("OTHER".equals(source) && !StringUtils.hasText(remark)) {
            throw new BizException(400, "来源为OTHER时必须填写备注");
        }
    }

    /**
     * 解析入库目标库位：优先该仓库的收货区(type=1)，否则取该仓库第一个启用库位。
     * 若都没有则抛异常（无库位无法入库）。
     */
    private Long resolveTargetLocation(Long warehouseId) {
        List<Location> receiving = locationMapper.selectList(new LambdaQueryWrapper<Location>()
                .eq(Location::getWarehouseId, warehouseId)
                .eq(Location::getType, 1)
                .eq(Location::getStatus, 1)
                .orderByAsc(Location::getId));
        if (!receiving.isEmpty()) {
            return receiving.get(0).getId();
        }
        List<Location> any = locationMapper.selectList(new LambdaQueryWrapper<Location>()
                .eq(Location::getWarehouseId, warehouseId)
                .eq(Location::getStatus, 1)
                .orderByAsc(Location::getId));
        if (!any.isEmpty()) {
            return any.get(0).getId();
        }
        throw new BizException(400, "仓库下没有可用库位，无法入库");
    }
}
