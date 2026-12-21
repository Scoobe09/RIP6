package ru.bmstu.rip.carrental.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Component
public class RedisCache {
    private static final Logger log = LoggerFactory.getLogger(RedisCache.class);
    private static final String LOADING = "loading:";

    // Если за время запроса к БД ключ удалили, старый ответ уже нельзя записывать в кэш.
    private static final RedisScript<Long> FINISH_LOAD = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            if ARGV[2] == '' then return redis.call('DEL', KEYS[1]) end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public RedisCache(StringRedisTemplate redis, ObjectMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    public <T> T get(String key, Duration ttl, TypeReference<T> type, Supplier<T> query) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            return query.get();
        }

        String token = null;
        try {
            String json = redis.opsForValue().get(key);
            if (json == null) {
                String marker = LOADING + UUID.randomUUID();
                if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, marker, Duration.ofSeconds(5)))) {
                    token = marker;
                }
            } else if (!json.startsWith(LOADING)) {
                T value = mapper.readValue(json, type);
                if (value != null) {
                    return value;
                }
                evict(List.of(key));
            }
        } catch (JacksonException ex) {
            log.warn("Ошибка чтения JSON из кэша для {}", key);
            evict(List.of(key));
        } catch (DataAccessException ex) {
            log.warn("Не удалось прочитать {} из Redis: {}", key, ex.getMessage());
        }

        if (token == null) {
            return query.get();
        }
        T result = null;
        try {
            result = query.get();
            return result;
        } finally {
            finishLoad(key, token, result, ttl);
        }
    }

    private void finishLoad(String key, String token, Object result, Duration ttl) {
        try {
            String json = result == null ? "" : mapper.writeValueAsString(result);
            redis.execute(FINISH_LOAD, List.of(key), token, json, Long.toString(ttl.toMillis()));
        } catch (DataAccessException | JacksonException ex) {
            log.warn("Не удалось записать {} в Redis: {}", key, ex.getMessage());
        }
    }

    public void evictAfterCommit(String... keys) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                evict(List.of(keys));
            }
        });
    }

    private void evict(List<String> keys) {
        try {
            redis.delete(keys);
        } catch (DataAccessException ex) {
            log.warn("Не удалось удалить {} из Redis: {}", keys, ex.getMessage());
        }
    }
}
