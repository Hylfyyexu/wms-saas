package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wms.entity.Goods;
import com.wms.entity.Location;
import com.wms.entity.Warehouse;
import com.wms.entity.WmsOrder;
import com.wms.mapper.GoodsMapper;
import com.wms.mapper.LocationMapper;
import com.wms.mapper.WarehouseMapper;
import com.wms.mapper.WmsOrderMapper;
import com.wms.vo.SearchGroupDTO;
import com.wms.vo.SearchItemDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 全局搜索 Service
 *
 * <p>跨 仓库 / 商品 / 订单 / 库位 四类做关键字模糊匹配，返回按模块分组的命中结果，
 * 供前端 ⌘K 命令面板展示。租户隔离由拦截器自动处理（四张都是业务表），
 * 这里只负责拼关键字条件和限条数，每类最多 6 条，避免结果过多。
 */
@Service
@RequiredArgsConstructor
public class SearchService {

    private final WarehouseMapper warehouseMapper;
    private final GoodsMapper goodsMapper;
    private final WmsOrderMapper wmsOrderMapper;
    private final LocationMapper locationMapper;

    public List<SearchGroupDTO> search(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return new ArrayList<>();
        }
        // 用独立 final 变量承载 trim 后的关键字，供 lambda 捕获（lambda 只能捕获 effectively final 变量）
        final String kw = keyword.trim();
        List<SearchGroupDTO> groups = new ArrayList<>();

        // 仓库：按名称 / 编码匹配
        LambdaQueryWrapper<Warehouse> ww = new LambdaQueryWrapper<>();
        ww.and(w -> w.like(Warehouse::getName, kw).or().like(Warehouse::getWarehouseCode, kw));
        ww.last("LIMIT 6");
        List<Warehouse> warehouses = warehouseMapper.selectList(ww);
        if (!warehouses.isEmpty()) {
            groups.add(group("WAREHOUSE", "仓库", "/warehouse", warehouses.stream().map(x -> {
                SearchItemDTO i = new SearchItemDTO();
                i.setId(x.getId());
                i.setTitle(x.getName());
                i.setSubtitle(x.getWarehouseCode());
                return i;
            }).collect(Collectors.toList())));
        }

        // 商品：按名称 / SKU编码 / 条形码匹配
        LambdaQueryWrapper<Goods> wg = new LambdaQueryWrapper<>();
        wg.and(w -> w.like(Goods::getName, kw).or().like(Goods::getSkuCode, kw)
                .or().like(Goods::getBarcode, kw));
        wg.last("LIMIT 6");
        List<Goods> goods = goodsMapper.selectList(wg);
        if (!goods.isEmpty()) {
            groups.add(group("GOODS", "商品", "/goods", goods.stream().map(x -> {
                SearchItemDTO i = new SearchItemDTO();
                i.setId(x.getId());
                i.setTitle(x.getName());
                i.setSubtitle(x.getSkuCode() + (x.getSpec() != null ? " · " + x.getSpec() : ""));
                return i;
            }).collect(Collectors.toList())));
        }

        // 订单：按订单号 / 买家姓名匹配
        LambdaQueryWrapper<WmsOrder> wo = new LambdaQueryWrapper<>();
        wo.and(w -> w.like(WmsOrder::getOrderNo, kw).or().like(WmsOrder::getBuyerName, kw));
        wo.last("LIMIT 6");
        List<WmsOrder> orders = wmsOrderMapper.selectList(wo);
        if (!orders.isEmpty()) {
            groups.add(group("ORDER", "订单", "/order", orders.stream().map(x -> {
                SearchItemDTO i = new SearchItemDTO();
                i.setId(x.getId());
                i.setTitle(x.getOrderNo());
                i.setSubtitle((x.getBuyerName() != null ? x.getBuyerName() : "")
                        + (x.getPlatform() != null ? " · " + x.getPlatform() : ""));
                return i;
            }).collect(Collectors.toList())));
        }

        // 库位：按库位编码匹配
        LambdaQueryWrapper<Location> wl = new LambdaQueryWrapper<>();
        wl.and(w -> w.like(Location::getLocationCode, kw));
        wl.last("LIMIT 6");
        List<Location> locations = locationMapper.selectList(wl);
        if (!locations.isEmpty()) {
            groups.add(group("LOCATION", "库位", "/location", locations.stream().map(x -> {
                SearchItemDTO i = new SearchItemDTO();
                i.setId(x.getId());
                i.setTitle(x.getLocationCode());
                i.setSubtitle("仓库 " + x.getWarehouseId());
                return i;
            }).collect(Collectors.toList())));
        }

        return groups;
    }

    private SearchGroupDTO group(String category, String label, String route, List<SearchItemDTO> items) {
        SearchGroupDTO g = new SearchGroupDTO();
        g.setCategory(category);
        g.setLabel(label);
        g.setRoute(route);
        g.setItems(items);
        return g;
    }
}
