package pet.project.notification.idempotency;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class RedisProcessedEventStore implements ProcessedEventStore {
    private static final String KEY_PREFIX = "notification:processed:email:";

    private final StringRedisTemplate redisTemplate;
    private final Duration ttl;

    public RedisProcessedEventStore(
            StringRedisTemplate redisTemplate,
            @Value("${notification.idempotency.ttl-days:7}") long ttlDays) {
        if (ttlDays <= 0) {
            throw new IllegalArgumentException("notification.idempotency.ttl-days must be positive");
        }
        this.redisTemplate = redisTemplate;
        this.ttl = Duration.ofDays(ttlDays);
    }

    @Override
    public boolean claim(UUID eventId) {
        Boolean claimed = redisTemplate.opsForValue()
                .setIfAbsent(KEY_PREFIX + eventId, Instant.now().toString(), ttl);
        return Boolean.TRUE.equals(claimed);
    }

    @Override
    public void release(UUID eventId) {
        redisTemplate.delete(KEY_PREFIX + eventId);
    }
}
