package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.Warehouse;
import org.apache.ibatis.annotations.Mapper;

/**
 * 仓库 Mapper
 *
 * <p>继承 BaseMapper&lt;Warehouse&gt; 自动获得单表 CRUD。
 * <b>注意：</b>这里的每个 SQL 都会被 TenantLineInnerInterceptor 自动加上
 * {@code WHERE tenant_id = ?}，所以 warehouse 的查询天然按当前租户隔离，
 * 不需要手动写 tenant_id 条件（与白名单表 sys_user 不同）。
 */
@Mapper
public interface WarehouseMapper extends BaseMapper<Warehouse> {
}
