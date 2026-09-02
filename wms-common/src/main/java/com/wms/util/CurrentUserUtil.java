package com.wms.util;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 当前登录用户工具
 *
 * <p>从 {@link SecurityContextHolder} 取 JWT 解析出的真实 userId。
 * {@link com.wms.security.JwtFilter} 解析 Token 后把 userId 放进
 * {@code authentication.setDetails(userId)}，这里统一取用。
 *
 * <p><b>为什么放 details 而不是 principal？</b>principal 是 username（字符串），
 * details 存的是 Long 类型的 userId，业务代码（记录操作人、生成单据 operatorId）
 * 需要的是 userId，避免再解析一次。
 *
 * <p><b>取不到时返回 null</b>（如内部任务、单元测试没有 SecurityContext 的线程），
 * 调用方需自行兜底（如回退为租户 ID 占位）。
 */
public final class CurrentUserUtil {

    private CurrentUserUtil() {
    }

    /**
     * 获取当前登录用户 ID（JWT 里的 userId）。
     *
     * @return userId；无认证上下文时返回 null
     */
    public static Long getUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return null;
        }
        Object details = auth.getDetails();
        return details instanceof Long ? (Long) details : null;
    }
}
