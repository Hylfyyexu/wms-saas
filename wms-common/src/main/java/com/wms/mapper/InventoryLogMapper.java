package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.InventoryLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * 库存流水 Mapper
 *
 * <p>只增不删（流水是审计记录，不做逻辑删除），继承 BaseMapper 提供 insert/select。
 */
@Mapper
public interface InventoryLogMapper extends BaseMapper<InventoryLog> {
}
