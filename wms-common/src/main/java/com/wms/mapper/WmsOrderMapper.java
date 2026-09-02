package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.WmsOrder;
import org.apache.ibatis.annotations.Mapper;

/**
 * 电商订单主表 Mapper
 */
@Mapper
public interface WmsOrderMapper extends BaseMapper<WmsOrder> {
}
