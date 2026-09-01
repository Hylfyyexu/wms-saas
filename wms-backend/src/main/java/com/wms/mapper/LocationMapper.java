package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.Location;
import org.apache.ibatis.annotations.Mapper;

/**
 * 库位 Mapper
 *
 * <p>继承 BaseMapper&lt;Location&gt; 自动获得单表 CRUD。
 * location 是业务表，租户隔离由拦截器自动处理。
 */
@Mapper
public interface LocationMapper extends BaseMapper<Location> {
}
