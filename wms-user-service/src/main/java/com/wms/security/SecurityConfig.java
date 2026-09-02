package com.wms.security;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.Collections;

/**
 * Spring Security 配置
 *
 * <p>这个类是认证与授权的"闸门"。用 Spring Security 提供一套声明式的安全规则：
 *
 * <p><b>核心概念：</b>
 * <ul>
 *   <li><b>无状态 Session（SessionCreationPolicy.STATELESS）</b>：我们不用 Session，
 *       每个请求靠 JWT 自证身份。这也是为什么能多实例横向扩展（无粘性会话）。</li>
 *   <li><b>放行白名单（permitAll）</b>：登录接口、接口文档、静态资源无需登录。</li>
 *   <li><b>其余接口（anyRequest.authenticated()）</b>：除白名单外全部必须登录。</li>
 *   <li><b>把 JwtFilter 插到 Security 过滤器链</b>：在 Spring Security 的认证过滤器前执行，
 *       把租户上下文设置好，供 Mybatis-Plus 拦截器使用。</li>
 *   <li><b>CSRF 关闭</b>：我们是前后端分离 + JWT，天然不依赖 Cookie Session，CSRF 攻击面很小。</li>
 * </ul>
 *
 * <p><b>关于跨域（CORS）</b>：开发时前端 Vite 跑 5173，后端 8080，是跨域。
 * 这里配置允许所有来源，方便开发；生产环境用 Nginx 同域反代后就不需要了。
 */
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtFilter jwtFilter;

    /**
     * 密码加密器：BCrypt
     * 登录时用 BCryptPasswordEncoder.matches() 校验，注册时用 encode()。
     * 全局注入，Service 里 @Autowired 使用。
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                // 关闭 CSRF（无状态 JWT 不需要）
                .csrf(csrf -> csrf.disable())
                // 无状态会话
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // 授权规则
                .authorizeHttpRequests(auth -> auth
                        // 放行登录
                        .requestMatchers("/api/auth/login").permitAll()
                        // 放行接口文档（Knife4j / Swagger）
                        .requestMatchers("/doc.html", "/webjars/**", "/v3/api-docs/**",
                                "/swagger-ui.html", "/swagger-ui/**", "/favicon.ico").permitAll()
                        // OPTIONS 预检请求放行
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        // 其余所有请求必须登录
                        .anyRequest().authenticated()
                )
                // 关掉默认的表单登录和 HTTP Basic（我们走 JWT）
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                // 把 JwtFilter 插到 UsernamePasswordAuthenticationFilter 之前
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                // 跨域
                .cors(cors -> cors.configurationSource(corsConfigurationSource()));
        return http.build();
    }

    /**
     * CORS 配置
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(Collections.singletonList("*"));
        config.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(Collections.singletonList("*"));
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
