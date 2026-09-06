package com.wms.controller;

import com.wms.common.PageResult;
import com.wms.common.Result;
import com.wms.dto.PageQuery;
import com.wms.service.NotificationService;
import com.wms.vo.NotificationVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 通知中心接口
 *
 * <p>全部要求登录（SecurityConfig anyRequest.authenticated()）。
 * 租户隔离 + 用户隔离在 Service 层保证，这里只做参数接收与转发。
 */
@Tag(name = "通知中心")
@RestController
@RequestMapping("/api/notification")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @Operation(summary = "分页查询我的通知")
    @GetMapping
    public Result<PageResult<NotificationVO>> list(PageQuery query) {
        return Result.success(notificationService.page(query.getPageNum(), query.getPageSize()));
    }

    @Operation(summary = "未读数量")
    @GetMapping("/unread-count")
    public Result<Long> unreadCount() {
        return Result.success(notificationService.unreadCount());
    }

    @Operation(summary = "标记单条已读")
    @PostMapping("/{id}/read")
    public Result<Void> markRead(@PathVariable Long id) {
        notificationService.markRead(id);
        return Result.success();
    }

    @Operation(summary = "全部标记为已读")
    @PostMapping("/read-all")
    public Result<Void> markAllRead() {
        notificationService.markAllRead();
        return Result.success();
    }
}
