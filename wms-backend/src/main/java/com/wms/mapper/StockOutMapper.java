package com.wms.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.StockOut;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 出库单主表 Mapper
 *
 * <p><b>单号查重必须跨租户：</b>{@code stock_out.uk_out_no} 是表级全局唯一索引，普通 selectCount
 * 会被租户拦截器拼 tenant_id 挡住跨租户查重。用 {@link #countByOutNo} 忽略租户查重。
 */
@Mapper
public interface StockOutMapper extends BaseMapper<StockOut> {

    /** 跨租户查询出库单号是否已存在（单号全局唯一校验） */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT COUNT(1) FROM stock_out WHERE out_no = #{no} AND is_deleted = 0")
    int countByOutNo(@Param("no") String no);
}
