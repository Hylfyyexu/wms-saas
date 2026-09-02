package com.wms.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.StockIn;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 入库单主表 Mapper
 *
 * <p>继承 BaseMapper 即获得单表 CRUD。租户隔离由 TenantLineInnerInterceptor 自动拼 WHERE tenant_id，
 * 不需要手动写租户条件。多表关联（带明细）的查询在 Service 里用两次查询组装，不写 join，
 * 保持简单清晰（也是"逻辑外键 + 应用层组装"的常见做法）。
 *
 * <p><b>单号查重必须跨租户（关键坑）：</b>{@code stock_in.uk_in_no} 是<b>表级全局唯一索引</b>，
 * 不区分租户。而普通 selectCount 会被租户拦截器自动拼上 tenant_id，导致<b>跨租户查不到已存在的单号</b>——
 * 例如 1001 已有 IN202609020001，1002 生成时查重被租户隔离挡住看不到它，从而也生成 IN202609020001，
 * 插入时撞表级唯一索引报 DuplicateKeyException。所以单号查重必须用 {@link #countByInNo}（忽略租户）。
 */
@Mapper
public interface StockInMapper extends BaseMapper<StockIn> {

    /**
     * 跨租户查询入库单号是否已存在（用于单号全局唯一校验）。
     * @InterceptorIgnore(tenantLine="true") 临时关闭租户拦截，因为单号是全局唯一的。
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT COUNT(1) FROM stock_in WHERE in_no = #{no} AND is_deleted = 0")
    int countByInNo(@Param("no") String no);
}
