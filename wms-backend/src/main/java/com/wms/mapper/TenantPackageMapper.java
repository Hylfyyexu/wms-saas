package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.TenantPackage;
import org.apache.ibatis.annotations.Mapper;

/**
 * 租户套餐 Mapper
 *
 * <p>套餐是平台级数据，{@code @TenantLineInnerInterceptor} 不会自动拼 tenant_id（参见
 * MybatisPlusConfig 中把它列为白名单），所以这里不需要额外处理租户隔离。
 */
@Mapper
public interface TenantPackageMapper extends BaseMapper<TenantPackage> {
}