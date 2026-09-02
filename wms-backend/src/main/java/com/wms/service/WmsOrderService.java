package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wms.common.BizException;
import com.wms.common.OrderStatus;
import com.wms.common.PageResult;
import com.wms.dto.OrderImportReq;
import com.wms.entity.Goods;
import com.wms.entity.WmsOrder;
import com.wms.entity.WmsOrderItem;
import com.wms.client.GoodsClient;
import com.wms.mapper.WmsOrderItemMapper;
import com.wms.mapper.WmsOrderMapper;
import com.wms.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 电商订单 Service —— F14 订单导入
 *
 * <p><b>订单导入设计（D-002 链路起点）：</b>
 * <ul>
 *   <li><b>order_no 全局唯一防重复导入</b>：导入前先查订单号是否存在，存在直接报"订单已导入"，
 *       避免重复导入同一订单导致重复拣货/重复出库。</li>
 *   <li>platform 枚举校验（D-009）。</li>
 *   <li>校验商品属于当前租户。</li>
 *   <li>导入后订单状态为"待拣货"(0)，等 PickingService 生成拣货单。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WmsOrderService {

    private final WmsOrderMapper wmsOrderMapper;
    private final WmsOrderItemMapper wmsOrderItemMapper;
    private final GoodsClient goodsClient;

    /**
     * 导入电商订单（订单头 + 明细一起落库）
     */
    @Transactional
    public Long importOrder(OrderImportReq req) {
        // 防重复导入：订单号全局唯一
        Long exist = wmsOrderMapper.selectCount(new LambdaQueryWrapper<WmsOrder>()
                .eq(WmsOrder::getOrderNo, req.getOrderNo()));
        if (exist != null && exist > 0) {
            throw new BizException(400, "订单已存在，请勿重复导入: " + req.getOrderNo());
        }
        // 平台枚举校验
        validatePlatform(req.getPlatform());
        // 商品归属校验：经 Feign 调商品服务（替代直连 GoodsMapper，服务解耦）
        for (OrderImportReq.OrderItemReq itemReq : req.getItems()) {
            Goods goods = goodsClient.getById(itemReq.getGoodsId()).getData();
            if (goods == null) {
                throw new BizException(400, "商品不存在: " + itemReq.getGoodsId());
            }
        }

        WmsOrder order = new WmsOrder();
        order.setTenantId(TenantContext.getRequiredTenantId());
        order.setOrderNo(req.getOrderNo());
        order.setPlatform(req.getPlatform());
        order.setBuyerName(req.getBuyerName());
        order.setBuyerPhone(req.getBuyerPhone());
        order.setAddress(req.getAddress());
        order.setWarehouseId(req.getWarehouseId());
        order.setStatus(OrderStatus.WAIT_PICK.getCode());
        order.setRemark(req.getRemark());
        wmsOrderMapper.insert(order);

        for (OrderImportReq.OrderItemReq itemReq : req.getItems()) {
            WmsOrderItem item = new WmsOrderItem();
            item.setTenantId(order.getTenantId());
            item.setOrderId(order.getId());
            item.setGoodsId(itemReq.getGoodsId());
            item.setQuantity(itemReq.getQuantity());
            wmsOrderItemMapper.insert(item);
        }
        return order.getId();
    }

    public PageResult<WmsOrder> page(Integer pageNum, Integer pageSize, String orderNo,
                                     String platform, Integer status) {
        LambdaQueryWrapper<WmsOrder> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(orderNo)) {
            wrapper.like(WmsOrder::getOrderNo, orderNo);
        }
        if (StringUtils.hasText(platform)) {
            wrapper.eq(WmsOrder::getPlatform, platform);
        }
        if (status != null) {
            wrapper.eq(WmsOrder::getStatus, status);
        }
        wrapper.orderByDesc(WmsOrder::getCreateTime);

        IPage<WmsOrder> page = wmsOrderMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getTotal(), page.getRecords());
    }

    public Map<String, Object> detail(Long id) {
        WmsOrder order = wmsOrderMapper.selectById(id);
        if (order == null) {
            throw new BizException(404, "订单不存在");
        }
        List<WmsOrderItem> items = wmsOrderItemMapper.selectList(
                new LambdaQueryWrapper<WmsOrderItem>()
                        .eq(WmsOrderItem::getOrderId, id)
                        .orderByAsc(WmsOrderItem::getId));
        Map<String, Object> result = new HashMap<>();
        result.put("header", order);
        result.put("items", items);
        return result;
    }

    /**
     * 更新订单状态（PickingService 调用来联动：生成拣货单->拣货中，拣货完成->已拣货）
     * 只允许合法流转。
     */
    public void updateStatus(Long id, OrderStatus target) {
        WmsOrder order = wmsOrderMapper.selectById(id);
        if (order == null) {
            throw new BizException(404, "订单不存在");
        }
        OrderStatus cur = OrderStatus.fromCode(order.getStatus());
        if (!canOrderTransit(cur, target)) {
            throw new BizException(400, "订单状态不允许从[" + cur.getDesc() + "]变更为[" + target.getDesc() + "]");
        }
        order.setStatus(target.getCode());
        wmsOrderMapper.updateById(order);
    }

    /** 订单状态机合法流转（供 PickingService 联动） */
    private boolean canOrderTransit(OrderStatus cur, OrderStatus target) {
        switch (cur) {
            case WAIT_PICK:
                return target == OrderStatus.PICKING;            // 生成拣货单
            case PICKING:
                return target == OrderStatus.PICKED || target == OrderStatus.CANCELLED; // 拣货完成或取消
            case PICKED:
                return target == OrderStatus.SHIPPED;            // 发货（二期）
            default:
                return false;                        // SHIPPED/CANCELLED 终态
        }
    }

    private void validatePlatform(String platform) {
        List<String> valid = Arrays.asList("TAOBAO", "JD", "PDD", "DOUYIN", "OTHER");
        if (!valid.contains(platform)) {
            throw new BizException(400, "非法的平台: " + platform
                    + "，可选 TAOBAO/JD/PDD/DOUYIN/OTHER");
        }
    }
}
