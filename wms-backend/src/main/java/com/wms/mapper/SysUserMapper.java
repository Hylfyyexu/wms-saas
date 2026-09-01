package com.wms.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.wms.entity.SysUser;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户 Mapper
 *
 * <p>继承 BaseMapper&lt;SysUser&gt; 后，Mybatis-Plus 自动提供：
 * selectById / selectList / insert / updateById / deleteById 等全套单表 CRUD，
 * 不需要写任何 SQL 和 XML。
 *
 * <p>复杂查询（多表 join、动态条件）才需要在这里加方法 + 写 XML，一期暂不需要。
 */
@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {
}
