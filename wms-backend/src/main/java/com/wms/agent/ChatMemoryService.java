package com.wms.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Agent 会话记忆服务（Redis，全局开发文档 §7.3）
 *
 * <p>把每个会话最近的消息存在 Redis，key 为 {@code agent:session:{sessionId}}，
 * value 为消息 JSON 列表（[{role, content}]），限制最近 {@link #MAX_HISTORY} 条。
 *
 * <p><b>为什么用 Redis 而不是只落库？</b><br>
 * 对话时每次都要读取历史拼上下文，Redis 快（内存）。MySQL 落全量用于审计/复盘
 * （AgentChatRecordMapper），Redis 只存最近热数据，两者互补。
 *
 * <p><b>存储格式：</b>
 * <pre>
 * key:   agent:session:abc123
 * value: [{"role":"user","content":"..."},{"role":"assistant","content":"..."}]
 * TTL:   1 天（防内存膨胀）
 * </pre>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatMemoryService {

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    /** 会话缓存前缀 */
    private static final String KEY_PREFIX = "agent:session:";
    /** 保留最近多少条历史消息 */
    private static final int MAX_HISTORY = 20;
    /** TTL：1 天 */
    private static final Duration TTL = Duration.ofDays(1);

    /**
     * 追加一条消息到会话记忆，并裁剪到最近 MAX_HISTORY 条。
     */
    public void append(String sessionId, String role, String content) {
        String key = KEY_PREFIX + sessionId;
        List<Map<String, Object>> history = load(sessionId);
        history.add(Map.of("role", role, "content", content));
        // 裁剪：只保留最近 MAX_HISTORY 条
        if (history.size() > MAX_HISTORY) {
            history = new ArrayList<>(history.subList(history.size() - MAX_HISTORY, history.size()));
        }
        try {
            redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(history), TTL);
        } catch (JsonProcessingException e) {
            log.warn("会话记忆序列化失败: {}", e.getMessage());
        }
    }

    /**
     * 读取会话最近的历史消息（不含 system 提示词）。
     */
    public List<Map<String, Object>> load(String sessionId) {
        String key = KEY_PREFIX + sessionId;
        String json = redisTemplate.opsForValue().get(key);
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<Map<String, Object>> list = objectMapper.readValue(json,
                    new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {
                    });
            return list == null ? new ArrayList<>() : list;
        } catch (JsonProcessingException e) {
            log.warn("会话记忆反序列化失败，清空重建: {}", e.getMessage());
            redisTemplate.delete(key);
            return new ArrayList<>();
        }
    }

    /**
     * 清空某个会话的历史。
     */
    public void clear(String sessionId) {
        redisTemplate.delete(KEY_PREFIX + sessionId);
    }
}