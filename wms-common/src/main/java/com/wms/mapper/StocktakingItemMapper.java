package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.StocktakingItem;
import org.apache.ibatis.annotations.Mapper;

/**
 * 盘点单明细 Mapper
 */
@Mapper
public interface StocktakingItemMapper extends BaseMapper<StocktakingItem> {
}
