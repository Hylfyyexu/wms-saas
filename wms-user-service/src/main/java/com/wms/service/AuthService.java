package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wms.common.BizException;
import com.wms.dto.LoginRequest;
import com.wms.entity.SysRole;
import com.wms.entity.SysUser;
import com.wms.entity.Tenant;
import com.wms.mapper.SysRoleMapper;
import com.wms.mapper.SysUserMapper;
import com.wms.mapper.TenantMapper;
import com.wms.security.JwtUtil;
import com.wms.vo.LoginResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 认证 Service：处理登录、登出
 *
 * <p>登录逻辑（对应需求文档 F3）：
 * <ol>
 *   <li>按用户名查用户（sys_user 表，全局唯一用户名）</li>
 *   <li>用户不存在 / 已删除 → 抛"用户名或密码错误"（不区分提示，防用户名枚举）</li>
 *   <li>账号停用（status=0）→ 拒绝登录</li>
 *   <li>BCrypt 校验密码（matches 比对）</li>
 *   <li>若该用户属于某租户，查租户：
 *       <ul>
 *         <li>租户不存在 → 拒绝</li>
 *         <li>租户停用 → 拒绝（F1: 停用租户下所有账号无法登录）</li>
 *         <li>租户到期（expire_time &lt; now）→ 拒绝（F2）</li>
 *       </ul></li>
 *   <li>查角色编码（塞进 Token / 返回给前端控制菜单）</li>
 *   <li>签发 JWT，返回 LoginResponse</li>
 * </ol>
 *
 * <p><b>安全设计点：</b>
 * <ul>
 *   <li><b>统一报错"用户名或密码错误"</b>：不告诉用户"用户名不存在"，防账号枚举攻击。</li>
 *   <li>但停用/到期是明确业务原因，返回具体提示，方便运营排查。</li>
 *   <li>密码用 BCrypt.matches() 比对，绝不解密（BCrypt 不可逆）。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final SysUserMapper userMapper;
    private final TenantMapper tenantMapper;
    private final SysRoleMapper roleMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    public LoginResponse login(LoginRequest req) {
        // 1. 查用户
        SysUser user = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, req.getUsername()));
        if (user == null) {
            throw new BizException(401, "用户名或密码错误");
        }

        // 2. 账号停用
        if (user.getStatus() == null || user.getStatus() == 0) {
            throw new BizException(401, "账号已停用，请联系管理员");
        }

        // 3. BCrypt 校验密码
        if (!passwordEncoder.matches(req.getPassword(), user.getPassword())) {
            throw new BizException(401, "用户名或密码错误");
        }

        // 4. 租户校验（平台管理员 tenantId 为 null，跳过）
        Long tenantId = user.getTenantId();
        if (tenantId != null) {
            Tenant tenant = tenantMapper.selectById(tenantId);
            if (tenant == null) {
                throw new BizException(401, "所属租户不存在");
            }
            if (tenant.getStatus() == null || tenant.getStatus() == 0) {
                throw new BizException(401, "所属租户已停用，无法登录");
            }
            if (tenant.getExpireTime() != null
                    && tenant.getExpireTime().isBefore(java.time.LocalDateTime.now())) {
                throw new BizException(401, "所属租户套餐已到期，请联系平台管理员续费");
            }
        }

        // 5. 查角色编码
        SysRole role = roleMapper.selectById(user.getRoleId());
        String roleCode = role == null ? null : role.getRoleCode();

        // 6. 签发 JWT
        String token = jwtUtil.generateToken(user.getId(), tenantId, user.getRoleId(), user.getUsername());

        // 7. 组装返回
        LoginResponse resp = new LoginResponse();
        resp.setToken(token);
        resp.setUserId(user.getId());
        resp.setUsername(user.getUsername());
        resp.setNickname(user.getNickname());
        resp.setTenantId(tenantId);
        resp.setRoleId(user.getRoleId());
        resp.setRoleCode(roleCode);
        return resp;
    }
}
