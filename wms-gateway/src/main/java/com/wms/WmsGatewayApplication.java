package com.wms;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * API 网关启动类
 */
@SpringBootApplication(scanBasePackages = "com.wms")
public class WmsGatewayApplication {
    public static void main(String[] args) {
        SpringApplication.run(WmsGatewayApplication.class, args);
    }
}
