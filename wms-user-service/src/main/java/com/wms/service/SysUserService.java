package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wms.common.BizException;
import com.wms.common.PageResult;
import com.wms.common.RoleCodes;
import com.wms.dto.ResetPasswordReq;
import com.wms.dto.SysUserSaveReq;
import com.wms.entity.SysRole;
import com.wms.entity.SysUser;
import com.wms.mapper.SysRoleMapper;
import com.wms.mapper.SysUserMapper;
import com.wms.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.List;

/**
 * 账号管理 Service（F4）
 *
 * <p><b>这是全项目最需要警惕越权的模块（D-004）。</b>原因：sys_user 表在租户拦截器白名单里，
 * Mybatis-Plus <b>不会</b>自动拼 tenant_id，任何一步漏掉手动条件，都会变成"查全库账号"——
 * 租户管理员就可能看到并操作别的租户的人。因此本类所有读写都必须走两个守门员：
 * <ol>
 *   <li><b>域守卫</b>：按当前登录者判定"管辖域"——租户管理员只能碰 {@code tenant_id = 当前租户} 的账号；
 *       平台管理员只能碰 {@code tenant_id IS NULL} 的平台账号。</li>
 *   <li><b>角色守卫</b>：能创建什么角色由后端根据操作者角色推断（租户管理员 → OPERATOR，
 *       平台管理员 → PLATFORM），绝不信任前端传的 roleId，防止"租户管理员把自己提权成平台管理员"。</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
public class SysUserService {

    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final PasswordEncoder passwordEncoder;

    // ==================== 分页 ====================

    /** 当前操作者管辖域内的账号分页（租户管理员=本租户 / 平台=平台账号） */
    public PageResult<SysUser> page(Integer pageNum, Integer pageSize, String keyword, Long operatorRoleId) {
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<>();
        // D-004：白名单表必须手动拼 tenant 条件
        if (isPlatform(operatorRoleId)) {
            wrapper.isNull(SysUser::getTenantId);
        } else {
            wrapper.eq(SysUser::getTenantId, TenantContext.getRequiredTenantId());
        }
        if (keyword != null && !keyword.isEmpty()) {
            wrapper.and(w -> w
                    .like(SysUser::getUsername, keyword)
                    .or().like(SysUser::getNickname, keyword));
        }
        wrapper.orderByDesc(SysUser::getCreateTime);

        IPage<SysUser> page = userMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        return PageResult.of(page.getTotal(), page.getRecords());
    }

    /**
     * 当前操作者管辖域内会出现哪些角色（前端用于渲染"角色"列 + 新建时区分）。
     * 平台域只有平台管理员；租户域有租户管理员 + 操作员。
     */
    public List<SysRole> rolesInDomain(Long operatorRoleId) {
        List<String> codes = isPlatform(operatorRoleId)
                ? Arrays.asList(RoleCodes.PLATFORM)
                : Arrays.asList(RoleCodes.TENANT_ADMIN, RoleCodes.OPERATOR);
        return roleMapper.selectList(
                new LambdaQueryWrapper<SysRole>().in(SysRole::getRoleCode, codes));
    }

    // ==================== 新增 ====================

    /**
     * 新增账号（F4）
     *
     * <p>角色与租户归属都由此方法按操作者推断，前端传的 username/nickname/password 才被信任。
     */
    public Long create(SysUserSaveReq req, Long operatorRoleId) {
        if (!StringUtils.hasText(req.getPassword())) {
            throw new BizException(400, "请设置初始密码");
        }
        if (req.getPassword().length() < 6) {
            throw new BizException(400, "密码长度至少 6 位");
        }
        checkUsernameUnique(req.getUsername(), null);

        String operatorCode = operatorCode(operatorRoleId);
        SysRole targetRole;
        SysUser entity = new SysUser();
        if (RoleCodes.PLATFORM.equals(operatorCode)) {
            // 平台管理员在平台域内新增：只能建平台管理员，tenant_id = null
            targetRole = requireRoleByCode(RoleCodes.PLATFORM);
            entity.setTenantId(null);
        } else if (RoleCodes.TENANT_ADMIN.equals(operatorCode)) {
            // 租户管理员新增：只能建本租户操作员（需求 F4），自动带 tenant_id（D-004）
            targetRole = requireRoleByCode(RoleCodes.OPERATOR);
            entity.setTenantId(TenantContext.getRequiredTenantId());
        } else {
            throw new BizException(403, "当前角色无权限创建账号");
        }

        entity.setUsername(req.getUsername());
        entity.setNickname(StringUtils.hasText(req.getNickname()) ? req.getNickname() : req.getUsername());
        entity.setPassword(passwordEncoder.encode(req.getPassword()));
        entity.setRoleId(targetRole.getId());
        entity.setStatus(1);
        userMapper.insert(entity);
        return entity.getId();
    }

    // ==================== 编辑 / 启停 / 改密 / 删除 ====================

    /**
     * 编辑账号：仅允许改昵称与状态。
     * 用户名是登录凭证、角色和租户归属是权限边界，都不允许在编辑时被篡改。
     */
    public void update(SysUserSaveReq req, Long operatorUserId, Long operatorRoleId) {
        if (req.getId() == null) {
            throw new BizException(400, "账号ID不能为空");
        }
        SysUser target = requireInDomain(req.getId(), operatorRoleId);
        // 自我保护：不允许把自己停用（否则当前会话可能被锁死且无人能救）
        if (target.getId().equals(operatorUserId)
                && req.getStatus() != null && req.getStatus() == 0) {
            throw new BizException(400, "不能停用当前登录账号");
        }

        SysUser upd = new SysUser();
        upd.setId(target.getId());
        upd.setNickname(req.getNickname());
        // status 为空则保留原值（MP updateById 不会更新 null 字段）
        upd.setStatus(req.getStatus());
        userMapper.updateById(upd);
    }

    /** 重置密码（可重置自己，也可重置管辖域内其他账号） */
    public void resetPassword(Long id, ResetPasswordReq req, Long operatorRoleId) {
        requireInDomain(id, operatorRoleId);
        SysUser upd = new SysUser();
        upd.setId(id);
        upd.setPassword(passwordEncoder.encode(req.getNewPassword()));
        userMapper.updateById(upd);
    }

    /** 删除账号（逻辑删除） */
    public void delete(Long id, Long operatorUserId, Long operatorRoleId) {
        SysUser target = requireInDomain(id, operatorRoleId);
        if (target.getId().equals(operatorUserId)) {
            throw new BizException(400, "不能删除当前登录账号");
        }
        userMapper.deleteById(id);
    }

    // ==================== 私有守卫 ====================

    /** 当前操作者是否为平台管理员（按角色编码判定，不依赖 id） */
    private boolean isPlatform(Long operatorRoleId) {
        return RoleCodes.PLATFORM.equals(operatorCode(operatorRoleId));
    }

    /** roleId → role_code，查不到按 500 处理（角色数据异常） */
    private String operatorCode(Long operatorRoleId) {
        SysRole role = operatorRoleId == null ? null : roleMapper.selectById(operatorRoleId);
        if (role == null || role.getRoleCode() == null) {
            throw new BizException(500, "当前账号角色数据异常");
        }
        return role.getRoleCode();
    }

    private SysRole requireRoleByCode(String code) {
        SysRole role = roleMapper.selectOne(
                new LambdaQueryWrapper<SysRole>().eq(SysRole::getRoleCode, code));
        if (role == null) {
            throw new BizException(500, "系统角色数据缺失：" + code);
        }
        return role;
    }

    /**
     * 域守卫：目标账号必须在当前操作者的管辖域内，否则 403。
     * 平台操作者 → 目标 tenant_id 必须为 null；租户操作者 → 目标 tenant_id 必须等于当前租户。
     */
    private SysUser requireInDomain(Long targetId, Long operatorRoleId) {
        SysUser target = targetId == null ? null : userMapper.selectById(targetId);
        if (target == null) {
            throw new BizException(404, "账号不存在");
        }
        if (isPlatform(operatorRoleId)) {
            if (target.getTenantId() != null) {
                throw new BizException(403, "平台管理员不能操作租户账号");
            }
        } else {
            Long scope = TenantContext.getRequiredTenantId();
            if (target.getTenantId() == null || !target.getTenantId().equals(scope)) {
                throw new BizException(403, "不能操作其他租户的账号");
            }
        }
        return target;
    }

    /** 用户名全局唯一校验（uk_username） */
    private void checkUsernameUnique(String username, Long excludeId) {
        if (!StringUtils.hasText(username)) {
            throw new BizException(400, "用户名不能为空");
        }
        LambdaQueryWrapper<SysUser> wrapper =
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username);
        if (excludeId != null) {
            wrapper.ne(SysUser::getId, excludeId);
        }
        Long count = userMapper.selectCount(wrapper);
        if (count != null && count > 0) {
            throw new BizException(400, "用户名已存在");
        }
    }
}
