package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.Notification;
import org.apache.ibatis.annotations.Mapper;

/**
 * 通知 Mapper
 *
 * <p>继承 BaseMapper&lt;Notification&gt; 自动获得单表 CRUD。
 * notification 是业务表，所有 SQL 都会被 TenantLineInnerInterceptor 自动拼
 * {@code WHERE tenant_id = ?}，再叠加 Service 层的 user_id 过滤即为「本人本租户」隔离。
 */
@Mapper
public interface NotificationMapper extends BaseMapper<Notification> {
}
