package com.wms.client;

import com.wms.common.BizException;
import com.wms.common.Result;
import com.wms.entity.Goods;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 商品服务 Feign 降级（STEP-32）——熔断/调用失败时的兜底。
 *
 * <p>当商品服务宕机、网络抖动或触发熔断（circuit open）时，Feign 不再傻等超时，
 * 而是走到这里快速失败，返回明确的"服务不可用"语义，避免请求线程被长时间占用导致雪崩。
 *
 * <p><b>为什么抛异常而不是返回 null？</b><br>
 * 订单导入必须校验商品存在；若降级返回 null，上层会误判为"商品不存在"（语义错误）。
 * 这里直接抛 {@link BizException}(503)，让调用方拿到"商品服务暂不可用"的准确信息。
 */
@Slf4j
@Component
public class GoodsClientFallback implements GoodsClient {

    @Override
    public Result<Goods> getById(Long id) {
        log.warn("商品服务不可用（熔断/降级），goodsId={}", id);
        throw new BizException(503, "商品服务暂不可用，请稍后重试");
    }
}
