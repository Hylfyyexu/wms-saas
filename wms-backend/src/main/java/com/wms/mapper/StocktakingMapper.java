package com.wms.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.Stocktaking;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 盘点单主表 Mapper
 *
 * <p><b>单号查重必须跨租户：</b>{@code stocktaking.uk_take_no} 是表级全局唯一索引，普通 selectCount
 * 会被租户拦截器拼 tenant_id 挡住跨租户查重。用 {@link #countByTakeNo} 忽略租户查重。
 */
@Mapper
public interface StocktakingMapper extends BaseMapper<Stocktaking> {

    /** 跨租户查询盘点单号是否已存在（单号全局唯一校验） */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT COUNT(1) FROM stocktaking WHERE take_no = #{no} AND is_deleted = 0")
    int countByTakeNo(@Param("no") String no);
}
