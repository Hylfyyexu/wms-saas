package com.wms.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 工具类
 *
 * <p>负责生成和解析 JWT Token。JWT = JSON Web Token，三段式结构：
 * <code>header.payload.signature</code>，用 base64 编码，可解码但不可篡改。
 *
 * <p><b>JWT 里存什么？（payload）</b><br>
 * <ul>
 *   <li>userId —— 用户 ID</li>
 *   <li>tenantId —— 租户 ID（平台管理员可能为 null）</li>
 *   <li>roleId —— 角色 ID</li>
 *   <li>username —— 用户名（方便日志）</li>
 *   <li>exp / iat —— 过期时间 / 签发时间</li>
 * </ul>
 * 登录成功后把这几个塞进 Token，后续请求只需解 Token 就能知道"谁、属于哪个租户、什么角色"，
 * 不用每次都查数据库。这就是无状态认证。
 *
 * <p><b>为什么用 HMAC-SHA256 对称密钥而不是 RSA？</b><br>
 * 本项目单服务端，对称密钥最简单且够安全（密钥不小于 32 字节）。RSA 非对称适合
 * 多服务互信（如微服务网关校验），一期单体用 HMAC 足够。
 *
 * <p><b>安全注意：</b>
 * <ul>
 *   <li>密钥必须是 &gt;= 32 字节，否则 jjwt 会抛 WeakKeyException。</li>
 *   <li>过期时间要有，防止 Token 永久有效。</li>
 *   <li>真实环境密钥应从环境变量注入（这里用占位符，生产改环境变量）。</li>
 * </ul>
 */
@Component
public class JwtUtil {

    /**
     * 签名密钥。jjwt 要求 &gt;= 32 字节。
     * <b>注意</b>：开发期用写死的值，上线前必须改成环境变量注入
     * （见 .gitignore，这个文件本身不含密钥，密钥放 application-local.yml 或环境变量）。
     */
    private static final String SECRET = "wms-saas-2026-secret-key-please-change-in-prod-000000";
    private static final long EXPIRE_MILLIS = 1000 * 60 * 60 * 24; // 24 小时

    private final SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

    /**
     * 生成 Token
     *
     * @param userId   用户 ID
     * @param tenantId 租户 ID（平台管理员传 null）
     * @param roleId   角色 ID
     * @param username 用户名
     * @return 签发的 JWT 字符串
     */
    public String generateToken(Long userId, Long tenantId, Long roleId, String username) {
        Date now = new Date();
        Date expire = new Date(now.getTime() + EXPIRE_MILLIS);
        return Jwts.builder()
                .subject(String.valueOf(userId))              // subject 放用户 ID
                .claim("userId", userId)
                .claim("tenantId", tenantId)                  // 平台管理员为 null
                .claim("roleId", roleId)
                .claim("username", username)
                .issuedAt(now)
                .expiration(expire)
                .signWith(key)
                .compact();
    }

    /**
     * 解析 Token，拿到全部 claims。
     * Token 非法/过期会抛异常，由 JwtFilter 捕获处理。
     */
    public Claims parseToken(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    /**
     * 便捷方法：从 Token 拿 userId
     */
    public Long getUserId(String token) {
        return parseToken(token).get("userId", Long.class);
    }
}
