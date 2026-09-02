package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.PickingItem;
import org.apache.ibatis.annotations.Mapper;

/**
 * 拣货单明细 Mapper
 */
@Mapper
public interface PickingItemMapper extends BaseMapper<PickingItem> {
}
