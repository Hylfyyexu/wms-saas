package com.wms;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 用户服务启动类
 */
@EnableScheduling
@SpringBootApplication(scanBasePackages = "com.wms")
public class WmsUserApplication {
    public static void main(String[] args) {
        SpringApplication.run(WmsUserApplication.class, args);
    }
}
