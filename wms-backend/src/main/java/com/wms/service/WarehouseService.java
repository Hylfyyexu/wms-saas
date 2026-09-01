package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wms.common.BizException;
import com.wms.common.PageResult;
import com.wms.dto.WarehouseSaveReq;
import com.wms.entity.Warehouse;
import com.wms.mapper.WarehouseMapper;
import com.wms.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

/**
 * 仓库 Service
 *
 * <p>业务逻辑都放这里，Controller 只做参数接收和转发。
 * <b>关键点：</b>
 * <ul>
 *   <li>warehouse 是业务表，租户隔离由拦截器自动处理（不手动写 tenant_id where）。
 *       但<b>新增时 tenant_id 要手动赋值</b>——因为 INSERT 的 tenant_id 拦截器只会
 *       拼 WHERE，不会自动填充值，必须从 TenantContext 取当前租户写入。</li>
 *   <li>编码唯一性：先查库给友好提示，避免撞 MySQL 唯一索引抛 500。</li>
 *   <li>删除走逻辑删除（@TableLogic），保留数据。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class WarehouseService {

    private final WarehouseMapper warehouseMapper;

    /**
     * 新增仓库
     * 只判断编码是否重复，其余字段直接落库。
     */
    public Long create(WarehouseSaveReq req) {
        checkCodeUnique(req.getWarehouseCode(), null);

        Warehouse entity = new Warehouse();
        BeanUtils.copyProperties(req, entity);
        // 关键：手动写入当前租户 ID（拦截器不负责 INSERT 的 tenant_id 赋值）
        entity.setTenantId(TenantContext.getRequiredTenantId());
        entity.setStatus(req.getStatus() == null ? 1 : req.getStatus());
        warehouseMapper.insert(entity);
        return entity.getId();
    }

    /**
     * 更新仓库
     * 更新时：id 必须存在且属于当前租户；编码唯一性校验要排除自身。
     */
    public void update(WarehouseSaveReq req) {
        if (req.getId() == null) {
            throw new BizException(400, "仓库ID不能为空");
        }
        Warehouse exist = warehouseMapper.selectById(req.getId());
        if (exist == null) {
            throw new BizException(404, "仓库不存在");
        }
        checkCodeUnique(req.getWarehouseCode(), req.getId());

        Warehouse entity = new Warehouse();
        BeanUtils.copyProperties(req, entity);
        entity.setTenantId(exist.getTenantId()); // 保持原租户，防止被篡改
        warehouseMapper.updateById(entity);
    }

    /**
     * 删除仓库（逻辑删除）
     * 注意：删除前应检查是否还有库位/库存挂在下面（二期增强），一期先简单删。
     */
    public void delete(Long id) {
        if (id == null) {
            throw new BizException(400, "仓库ID不能为空");
        }
        Warehouse exist = warehouseMapper.selectById(id);
        if (exist == null) {
            throw new BizException(404, "仓库不存在");
        }
        warehouseMapper.deleteById(id);
    }

    /**
     * 分页查询
     * keyword 匹配仓库编码或名称。
     * 由于拦截器自动加 tenant_id 条件，这里查出来的天然是当前租户的数据。
     */
    public PageResult<Warehouse> page(Integer pageNum, Integer pageSize, String keyword) {
        LambdaQueryWrapper<Warehouse> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isEmpty()) {
            wrapper.and(w -> w
                    .like(Warehouse::getWarehouseCode, keyword)
                    .or().like(Warehouse::getName, keyword));
        }
        wrapper.orderByDesc(Warehouse::getCreateTime);

        IPage<Warehouse> page = warehouseMapper.selectPage(
                new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getTotal(), page.getRecords());
    }

    /**
     * 详情
     */
    public Warehouse getById(Long id) {
        return warehouseMapper.selectById(id);
    }

    /**
     * 编码唯一性校验
     * @param code 要校验的编码
     * @param excludeId 排除的 ID（更新时用），null 表示新增
     */
    private void checkCodeUnique(String code, Long excludeId) {
        LambdaQueryWrapper<Warehouse> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Warehouse::getWarehouseCode, code);
        if (excludeId != null) {
            wrapper.ne(Warehouse::getId, excludeId);
        }
        // 拦截器自动加了 tenant_id，所以这里天然只查当前租户的编码，不会误判别的租户
        Long count = warehouseMapper.selectCount(wrapper);
        if (count != null && count > 0) {
            throw new BizException(400, "仓库编码已存在");
        }
    }
}
