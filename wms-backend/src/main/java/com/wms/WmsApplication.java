package com.wms;

import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * WMS 后端启动类
 *
 * <p>这是整个 SpringBoot 应用的入口。启动时会做这些事：
 * <ol>
 *   <li>扫描 com.wms 包及其子包下的所有 @Component/@Service/@Controller/@Mapper 等注解</li>
 *   <li>根据 pom.xml 里的 starter 自动装配：Web 容器(Tomcat)、数据源(HikariCP)、Redis、Security</li>
 *   <li>读取 application.yml 的配置</li>
 * </ol>
 *
 * <p><b>为什么必须放在 com.wms 根包下？</b><br>
 * SpringBoot 的默认扫描规则是「从启动类所在包开始，向下扫描所有子包」。
 * 如果启动类放在 com.wms.app，而业务代码在 com.wms.service，
 * 那 service 包就扫不到，所有 @Service 都不会生效，表现为「Bean 找不到」的诡异报错。
 * 所以启动类永远放在最外层根包。
 *
 * @author 发印
 */
@SpringBootApplication
@EnableFeignClients(basePackages = "com.wms")   // STEP-31：启用 Feign，basePackages 覆盖 com.wms.client 下的 Feign 客户端
@EnableScheduling   // D-005：开启定时任务（租户到期自动禁用）
public class WmsApplication {

    public static void main(String[] args) {
        SpringApplication.run(WmsApplication.class, args);
    }
}
