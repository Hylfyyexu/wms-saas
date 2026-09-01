package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wms.common.BizException;
import com.wms.common.PageResult;
import com.wms.dto.LocationSaveReq;
import com.wms.entity.Location;
import com.wms.entity.Warehouse;
import com.wms.mapper.LocationMapper;
import com.wms.mapper.WarehouseMapper;
import com.wms.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

/**
 * 库位 Service
 *
 * <p>库位挂在仓库下，额外多一层校验：<b>warehouse_id 必须属于当前租户</b>。
 * 因为 LocationMapper 走租户拦截，直接查 warehouse 时拦截器已经按当前租户过滤了，
 * 所以"查到就是本租户的，查不到就是别家的或不存在"——这是借力拦截器做归属校验。
 */
@Service
@RequiredArgsConstructor
public class LocationService {

    private final LocationMapper locationMapper;
    private final WarehouseMapper warehouseMapper;

    /**
     * 新增库位
     */
    public Long create(LocationSaveReq req) {
        // 校验仓库属于当前租户（拦截器已按当前租户过滤 warehouse）
        checkWarehouseBelongs(req.getWarehouseId());
        checkCodeUnique(req.getWarehouseId(), req.getLocationCode(), null);

        Location entity = new Location();
        BeanUtils.copyProperties(req, entity);
        entity.setTenantId(TenantContext.getRequiredTenantId());
        entity.setStatus(req.getStatus() == null ? 1 : req.getStatus());
        locationMapper.insert(entity);
        return entity.getId();
    }

    /**
     * 更新库位
     */
    public void update(LocationSaveReq req) {
        if (req.getId() == null) {
            throw new BizException(400, "库位ID不能为空");
        }
        Location exist = locationMapper.selectById(req.getId());
        if (exist == null) {
            throw new BizException(404, "库位不存在");
        }
        checkWarehouseBelongs(req.getWarehouseId());
        checkCodeUnique(req.getWarehouseId(), req.getLocationCode(), req.getId());

        Location entity = new Location();
        BeanUtils.copyProperties(req, entity);
        entity.setTenantId(exist.getTenantId());
        locationMapper.updateById(entity);
    }

    /**
     * 删除库位（逻辑删除）
     */
    public void delete(Long id) {
        if (id == null) {
            throw new BizException(400, "库位ID不能为空");
        }
        Location exist = locationMapper.selectById(id);
        if (exist == null) {
            throw new BizException(404, "库位不存在");
        }
        locationMapper.deleteById(id);
    }

    /**
     * 分页查询
     * 支持按仓库过滤（warehouseId 可选）+ keyword 模糊匹配库位编码。
     */
    public PageResult<Location> page(Integer pageNum, Integer pageSize, String keyword, Long warehouseId) {
        LambdaQueryWrapper<Location> wrapper = new LambdaQueryWrapper<>();
        if (warehouseId != null) {
            wrapper.eq(Location::getWarehouseId, warehouseId);
        }
        if (keyword != null && !keyword.isEmpty()) {
            wrapper.and(w -> w.like(Location::getLocationCode, keyword)
                    .or().like(Location::getType, keyword));
        }
        wrapper.orderByAsc(Location::getWarehouseId).orderByAsc(Location::getLocationCode);

        IPage<Location> page = locationMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getTotal(), page.getRecords());
    }

    /**
     * 详情
     */
    public Location getById(Long id) {
        return locationMapper.selectById(id);
    }

    /**
     * 校验仓库属于当前租户
     * 拦截器已给 warehouse 查询加了当前租户条件，所以 selectById 查到 = 本租户，null = 别家/不存在。
     */
    private void checkWarehouseBelongs(Long warehouseId) {
        Warehouse warehouse = warehouseMapper.selectById(warehouseId);
        if (warehouse == null) {
            throw new BizException(400, "所属仓库不存在或不属于当前租户");
        }
    }

    /**
     * 库位编码在【同一仓库内】唯一
     */
    private void checkCodeUnique(Long warehouseId, String code, Long excludeId) {
        LambdaQueryWrapper<Location> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Location::getWarehouseId, warehouseId)
                .eq(Location::getLocationCode, code);
        if (excludeId != null) {
            wrapper.ne(Location::getId, excludeId);
        }
        Long count = locationMapper.selectCount(wrapper);
        if (count != null && count > 0) {
            throw new BizException(400, "该仓库下库位编码已存在");
        }
    }
}
