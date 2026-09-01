package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wms.common.BizException;
import com.wms.common.PageResult;
import com.wms.dto.GoodsSaveReq;
import com.wms.entity.Goods;
import com.wms.mapper.GoodsMapper;
import com.wms.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

/**
 * 商品 SKU Service
 *
 * <p>SKU 是库存和 Agent 补货的基础。核心字段 safety_stock（安全库存）在这里维护。
 * 租户隔离靠拦截器，编码唯一靠 uk_tenant_sku 索引 + 前置校验。
 */
@Service
@RequiredArgsConstructor
public class GoodsService {

    private final GoodsMapper goodsMapper;

    /**
     * 新增 SKU
     */
    public Long create(GoodsSaveReq req) {
        checkCodeUnique(req.getSkuCode(), null);

        Goods entity = new Goods();
        BeanUtils.copyProperties(req, entity);
        entity.setTenantId(TenantContext.getRequiredTenantId());
        entity.setSafetyStock(req.getSafetyStock() == null ? 0 : req.getSafetyStock());
        entity.setStatus(req.getStatus() == null ? 1 : req.getStatus());
        goodsMapper.insert(entity);
        return entity.getId();
    }

    /**
     * 更新 SKU
     */
    public void update(GoodsSaveReq req) {
        if (req.getId() == null) {
            throw new BizException(400, "商品ID不能为空");
        }
        Goods exist = goodsMapper.selectById(req.getId());
        if (exist == null) {
            throw new BizException(404, "商品不存在");
        }
        checkCodeUnique(req.getSkuCode(), req.getId());

        Goods entity = new Goods();
        BeanUtils.copyProperties(req, entity);
        entity.setTenantId(exist.getTenantId());
        entity.setSafetyStock(req.getSafetyStock() == null ? 0 : req.getSafetyStock());
        goodsMapper.updateById(entity);
    }

    /**
     * 删除 SKU（逻辑删除）
     */
    public void delete(Long id) {
        if (id == null) {
            throw new BizException(400, "商品ID不能为空");
        }
        Goods exist = goodsMapper.selectById(id);
        if (exist == null) {
            throw new BizException(404, "商品不存在");
        }
        goodsMapper.deleteById(id);
    }

    /**
     * 分页查询
     * keyword 匹配 SKU 编码或名称。
     */
    public PageResult<Goods> page(Integer pageNum, Integer pageSize, String keyword) {
        LambdaQueryWrapper<Goods> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isEmpty()) {
            wrapper.and(w -> w.like(Goods::getSkuCode, keyword)
                    .or().like(Goods::getName, keyword));
        }
        wrapper.orderByDesc(Goods::getCreateTime);

        IPage<Goods> page = goodsMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getTotal(), page.getRecords());
    }

    /**
     * 详情
     */
    public Goods getById(Long id) {
        return goodsMapper.selectById(id);
    }

    /**
     * SKU 编码租户内唯一校验
     */
    private void checkCodeUnique(String code, Long excludeId) {
        LambdaQueryWrapper<Goods> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Goods::getSkuCode, code);
        if (excludeId != null) {
            wrapper.ne(Goods::getId, excludeId);
        }
        Long count = goodsMapper.selectCount(wrapper);
        if (count != null && count > 0) {
            throw new BizException(400, "SKU编码已存在");
        }
    }
}
