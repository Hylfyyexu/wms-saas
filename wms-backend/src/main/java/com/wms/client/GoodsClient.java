package com.wms.client;

import com.wms.common.Result;
import com.wms.entity.Goods;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * 商品服务 Feign 客户端（STEP-31）
 *
 * <p>订单导入需要校验「商品是否属于当前租户」，但商品已是独立微服务（wms-goods-service）。
 * 这里不再直连 GoodsMapper，而是通过 Feign 走服务发现调商品服务，实现服务解耦。
 *
 * <p>调用链：网关(8090) → wms-backend(订单导入) → [Feign lb://wms-goods-service] → wms-goods-service。
 * 鉴权与租户由 {@link FeignAuthInterceptor} 透传原始请求的 JWT / Tenant-Id 头。
 */
@FeignClient(name = "wms-goods-service", fallback = GoodsClientFallback.class)
public interface GoodsClient {

    @GetMapping("/api/goods/{id}")
    Result<Goods> getById(@PathVariable("id") Long id);
}
