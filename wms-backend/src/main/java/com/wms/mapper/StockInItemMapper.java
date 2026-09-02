package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.StockInItem;
import org.apache.ibatis.annotations.Mapper;

/**
 * 入库单明细 Mapper
 *
 * <p>明细同样受租户拦截器保护。查询某单的明细：selectList(stockInId=xxx)，拦截器自动加 tenant_id。
 */
@Mapper
public interface StockInItemMapper extends BaseMapper<StockInItem> {
}
