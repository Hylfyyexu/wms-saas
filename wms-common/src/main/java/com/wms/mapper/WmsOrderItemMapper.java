package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.WmsOrderItem;
import org.apache.ibatis.annotations.Mapper;

/**
 * 电商订单明细 Mapper
 */
@Mapper
public interface WmsOrderItemMapper extends BaseMapper<WmsOrderItem> {
}
