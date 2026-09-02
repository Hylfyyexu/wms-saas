package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wms.common.BizException;
import com.wms.common.PageResult;
import com.wms.common.RoleCodes;
import com.wms.dto.TenantSaveReq;
import com.wms.entity.SysRole;
import com.wms.entity.SysUser;
import com.wms.entity.Tenant;
import com.wms.entity.TenantPackage;
import com.wms.mapper.SysRoleMapper;
import com.wms.mapper.SysUserMapper;
import com.wms.mapper.TenantMapper;
import com.wms.mapper.TenantPackageMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 租户 Service（F1 租户管理，仅平台管理员）
 *
 * <p>tenant / sys_user 都在租户拦截器白名单里（MybatisPlusConfig.IGNORE_TABLES），
 * 平台管理员查询时不会（也不该）被拼 tenant_id，天然可见全部租户——
 * 这正是平台侧的语义：平台管理所有租户，不参与行级隔离。
 *
 * <p><b>关键事务点：</b>{@link #create} 在同一个事务里完成两件事：
 * <ol>
 *   <li>插入租户（tenant）</li>
 *   <li>创建该租户的初始「租户管理员」账号（sys_user）</li>
 * </ol>
 * 任一步失败整体回滚，避免出现"有租户无管理员"的孤儿数据。
 */
@Service
@RequiredArgsConstructor
public class TenantService {

    private final TenantMapper tenantMapper;
    private final TenantPackageMapper packageMapper;
    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final PasswordEncoder passwordEncoder;

    /**
     * 新增租户（可携带初始租户管理员账号）
     *
     * @return 新租户 ID
     */
    @Transactional(rollbackFor = Exception.class)
    public Long create(TenantSaveReq req) {
        checkTenantNameUnique(req.getTenantName(), null);
        checkPackageEnabled(req.getPackageId());

        // 1. 落租户
        Tenant entity = new Tenant();
        BeanUtils.copyProperties(req, entity);
        entity.setId(null);
        entity.setStatus(1);
        if (entity.getExpireTime() == null) {
            // 默认有效期一年（演示友好），D-005 定时任务按 expire_time 自动停用
            entity.setExpireTime(LocalDateTime.now().plusYears(1));
        }
        tenantMapper.insert(entity);

        // 2. 可选：同事务创建初始租户管理员
        if (StringUtils.hasText(req.getAdminUsername())) {
            createInitialAdmin(entity.getId(), req.getAdminUsername(), req.getAdminPassword());
        }
        return entity.getId();
    }

    /** 更新租户基本信息（租户名/联系人/电话/套餐/到期时间） */
    public void update(TenantSaveReq req) {
        if (req.getId() == null) {
            throw new BizException(400, "租户ID不能为空");
        }
        Tenant exist = requireTenant(req.getId());
        checkTenantNameUnique(req.getTenantName(), req.getId());
        checkPackageEnabled(req.getPackageId());

        Tenant entity = new Tenant();
        // 注意：Tenant 实体没有 adminUsername/adminPassword 属性，
        // BeanUtils 会自动跳过这两个源的复制 → 编辑时天然不会触碰初始管理员账号
        BeanUtils.copyProperties(req, entity);
        // 状态走专门的启停接口，这里不允许被表单覆盖
        entity.setStatus(null);
        tenantMapper.updateById(entity);
    }

    /**
     * 启停租户（F1）
     *
     * <p>停用后该租户所有账号无法登录——AuthService.login 已按 tenant.status 拦截，
     * 这里只负责把状态写对。删除同理（逻辑删除后登录会查不到租户）。
     */
    public void changeStatus(Long id, Integer status) {
        Tenant exist = requireTenant(id);
        if (status == null || (status != 0 && status != 1)) {
            throw new BizException(400, "状态值非法，仅支持 0/1");
        }
        if (exist.getStatus() != null && exist.getStatus().equals(status)) {
            return; // 幂等：已是目标状态直接返回
        }
        Tenant upd = new Tenant();
        upd.setId(id);
        upd.setStatus(status);
        tenantMapper.updateById(upd);
    }

    /** 删除租户（逻辑删除 is_deleted=1，不物理删除，保护历史单据） */
    public void delete(Long id) {
        requireTenant(id);
        tenantMapper.deleteById(id);
    }

    /**
     * D-005 定时任务核心：禁用所有「已启用但已过期」的租户
     *
     * <p>规则：status=1（启用）且 expire_time < 当前时间 的租户，统一置 status=0（停用）。
     * 停用的租户其账号在 {@code AuthService.login} 按 tenant.status 拦截，无法登录——
     * 与 STEP-19 的手动启停共用同一条"状态→登录"链路，无需重复实现鉴权。
     *
     * <p><b>为何直接批量 UPDATE 而非逐条改？</b>数据量小且是定时扫表，一条 SQL 更简洁；
     * 日切幂等（已停用的不会被再次扫到）。返回受影响行数，便于调度器记日志。
     *
     * <p><b>隔离性：</b>tenant 表在租户拦截器白名单内（无 tenant_id 列），
     * 这里操作的是平台维度的全部租户，天然不涉及行级隔离，安全。
     *
     * @return 被禁用的租户数量
     */
    @Transactional(rollbackFor = Exception.class)
    public int disableExpiredTenants() {
        LambdaUpdateWrapper<Tenant> uw = new LambdaUpdateWrapper<Tenant>()
                .eq(Tenant::getStatus, 1)
                .lt(Tenant::getExpireTime, LocalDateTime.now());
        Tenant upd = new Tenant();
        upd.setStatus(0);
        return tenantMapper.update(upd, uw);
    }

    /** 平台侧分页查询租户（keyword 匹配租户名/联系人） */
    public PageResult<Tenant> page(Integer pageNum, Integer pageSize, String keyword) {
        LambdaQueryWrapper<Tenant> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isEmpty()) {
            wrapper.and(w -> w
                    .like(Tenant::getTenantName, keyword)
                    .or().like(Tenant::getContact, keyword));
        }
        wrapper.orderByDesc(Tenant::getCreateTime);
        IPage<Tenant> page = tenantMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getTotal(), page.getRecords());
    }

    /** 租户详情（供回显） */
    public Tenant getById(Long id) {
        return tenantMapper.selectById(id);
    }

    /** 启用中的套餐列表（创建/编辑租户时下拉，停用套餐不允许被新订阅） */
    public List<TenantPackage> enabledPackages() {
        return packageMapper.selectList(
                new LambdaQueryWrapper<TenantPackage>()
                        .eq(TenantPackage::getStatus, 1)
                        .orderByAsc(TenantPackage::getId));
    }

    /** 校验租户存在并返回 */
    private Tenant requireTenant(Long id) {
        if (id == null) {
            throw new BizException(400, "租户ID不能为空");
        }
        Tenant exist = tenantMapper.selectById(id);
        if (exist == null) {
            throw new BizException(404, "租户不存在");
        }
        return exist;
    }

    /** 租户名唯一性（uk_tenant_name，先查库给友好提示，避免撞唯一索引报 500） */
    private void checkTenantNameUnique(String name, Long excludeId) {
        if (!StringUtils.hasText(name)) {
            throw new BizException(400, "租户名称不能为空");
        }
        LambdaQueryWrapper<Tenant> wrapper =
                new LambdaQueryWrapper<Tenant>().eq(Tenant::getTenantName, name);
        if (excludeId != null) {
            wrapper.ne(Tenant::getId, excludeId);
        }
        Long count = tenantMapper.selectCount(wrapper);
        if (count != null && count > 0) {
            throw new BizException(400, "租户名称已存在");
        }
    }

    /** 套餐必须存在且处于启用状态，否则不允许创建/改配到该套餐 */
    private void checkPackageEnabled(Long packageId) {
        if (packageId == null) {
            throw new BizException(400, "请选择套餐");
        }
        TenantPackage pkg = packageMapper.selectById(packageId);
        if (pkg == null || pkg.getStatus() == null || pkg.getStatus() != 1) {
            throw new BizException(400, "所选套餐不存在或已停用");
        }
    }

    /**
     * 创建初始租户管理员账号（F4 的账号来源）
     *
     * <p>sys_user 是白名单表，INSERT 不会被拦截器自动填 tenant_id，
     * 所以这里手动 setTenantId —— 与 D-004 的口径一致。
     */
    private void createInitialAdmin(Long tenantId, String username, String rawPassword) {
        if (!StringUtils.hasText(rawPassword)) {
            throw new BizException(400, "请设置初始管理员密码");
        }
        Long exists = userMapper.selectCount(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username));
        if (exists != null && exists > 0) {
            throw new BizException(400, "管理员账号名已被占用");
        }
        // 按 role_code 查租户管理员角色 id，绝不硬编码 2（防数据库重建后错配）
        SysRole adminRole = roleMapper.selectOne(
                new LambdaQueryWrapper<SysRole>().eq(SysRole::getRoleCode, RoleCodes.TENANT_ADMIN));
        if (adminRole == null) {
            throw new BizException(500, "系统角色数据缺失：TENANT_ADMIN");
        }

        SysUser admin = new SysUser();
        admin.setUsername(username);
        admin.setPassword(passwordEncoder.encode(rawPassword));
        admin.setNickname(username);
        admin.setRoleId(adminRole.getId());
        admin.setTenantId(tenantId);
        admin.setStatus(1);
        userMapper.insert(admin);
    }
}
