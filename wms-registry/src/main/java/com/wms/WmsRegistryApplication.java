package com.wms;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.netflix.eureka.server.EnableEurekaServer;

/**
 * Eureka 注册中心启动类。
 * 本服务作为纯注册中心，自身不注册、不拉取注册表（standalone 模式）。
 * 端口固定 8761，其他微服务通过 EUREKA_URL 指向它完成注册与发现。
 */
@EnableEurekaServer
@SpringBootApplication(scanBasePackages = "com.wms")
public class WmsRegistryApplication {

    public static void main(String[] args) {
        SpringApplication.run(WmsRegistryApplication.class, args);
    }
}
