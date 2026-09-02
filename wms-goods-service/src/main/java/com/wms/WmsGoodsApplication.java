package com.wms;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 商品(SKU)微服务启动类。
 *
 * <p>与 wms-user-service 同样的拆分范式：
 * <ul>
 *   <li>scanBasePackages="com.wms" → 扫到 wms-common 里的 JwtFilter / JwtUtil / 多租户拦截器（自动装配）。</li>
 *   <li>依赖 wms-common 里的 Goods 实体与 GoodsMapper，无需在本模块重复定义。</li>
 *   <li>eureka-client starter 自动把本服务注册到 Eureka Server(8761)，网关用 lb://wms-goods-service 发现它。</li>
 * </ul>
 */
@SpringBootApplication(scanBasePackages = "com.wms")
public class WmsGoodsApplication {

    public static void main(String[] args) {
        SpringApplication.run(WmsGoodsApplication.class, args);
    }
}
