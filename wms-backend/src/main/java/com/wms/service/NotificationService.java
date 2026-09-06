package com.wms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.wms.common.BizException;
import com.wms.common.PageResult;
import com.wms.entity.Notification;
import com.wms.mapper.NotificationMapper;
import com.wms.util.CurrentUserUtil;
import com.wms.vo.NotificationVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 通知 Service
 *
 * <p>隔离策略：notification 是业务表，Mybatis-Plus 拦截器自动拼 {@code tenant_id = ?}；
 * 再加 {@code user_id = ?} 形成「本人 + 本租户」双重过滤，确保账号只能看自己的通知。
 * 标记已读时用 selectById 二次校验归属，杜绝改 URL 里的 id 越权读/改他人通知。
 */
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationMapper notificationMapper;

    /**
     * 我的通知分页
     */
    public PageResult<NotificationVO> page(Integer pageNum, Integer pageSize) {
        Long userId = CurrentUserUtil.getUserId();
        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Notification::getUserId, userId);
        wrapper.orderByDesc(Notification::getCreateTime);
        IPage<Notification> page = notificationMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<NotificationVO> list = page.getRecords().stream().map(this::toVO).collect(Collectors.toList());
        return PageResult.of(page.getTotal(), list);
    }

    /**
     * 未读数量
     */
    public long unreadCount() {
        Long userId = CurrentUserUtil.getUserId();
        if (userId == null) {
            return 0L;
        }
        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Notification::getUserId, userId).eq(Notification::getIsRead, 0);
        return notificationMapper.selectCount(wrapper);
    }

    /**
     * 标记单条已读（校验归属，防越权）
     */
    public void markRead(Long id) {
        Long userId = CurrentUserUtil.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        Notification exist = notificationMapper.selectById(id);
        if (exist == null || !userId.equals(exist.getUserId())) {
            throw new BizException(404, "通知不存在");
        }
        Notification update = new Notification();
        update.setId(id);
        update.setIsRead(1);
        notificationMapper.updateById(update);
    }

    /**
     * 全部标记为已读
     */
    public void markAllRead() {
        Long userId = CurrentUserUtil.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Notification::getUserId, userId).eq(Notification::getIsRead, 0);
        Notification update = new Notification();
        update.setIsRead(1);
        notificationMapper.update(update, wrapper);
    }

    private NotificationVO toVO(Notification n) {
        NotificationVO vo = new NotificationVO();
        vo.setId(n.getId());
        vo.setType(n.getType());
        vo.setTypeLabel(typeLabel(n.getType()));
        vo.setTitle(n.getTitle());
        vo.setContent(n.getContent());
        vo.setRefType(n.getRefType());
        vo.setRefId(n.getRefId());
        vo.setRead(n.getIsRead() != null && n.getIsRead() == 1);
        vo.setCreateTime(n.getCreateTime());
        return vo;
    }

    private String typeLabel(String type) {
        if (type == null) {
            return "系统";
        }
        switch (type) {
            case "STOCK_IN":
                return "入库";
            case "STOCK_OUT":
                return "出库";
            case "LOW_STOCK":
                return "库存预警";
            case "PICKING":
                return "拣货";
            default:
                return "系统";
        }
    }
}
