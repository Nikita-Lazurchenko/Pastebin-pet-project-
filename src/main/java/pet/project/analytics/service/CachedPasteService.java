package pet.project.analytics.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import pet.project.paste.repository.PasteRepository;
import pet.project.paste.dto.CachedPasteDto;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

@Slf4j
@Service
@RequiredArgsConstructor
public class CachedPasteService {
    public static final int TOP_LIMIT = 50;
    private static final String TOP_AUTHOR_PASTES_KEY = "pastes:top-authors";
    private static final String PASTE_PAYLOAD_PREFIX = "paste:payload:";
    private static final Duration PASTE_TTL = Duration.ofMinutes(35);

    private final PasteRepository pasteRepository;
    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;
    private final ReentrantLock refreshLock = new ReentrantLock();

    @Scheduled(fixedDelay = 300_000, initialDelay = 10_000)
    public void refreshCacheInBackground() {
        if (!refreshLock.tryLock()) {
            return;
        }
        try {
            cacheTopAuthorPastes();
        } catch (Exception e) {
            log.error("Failed to refresh popular pastes cache", e);
        } finally {
            refreshLock.unlock();
        }
    }

    public List<CachedPasteDto> cacheTopAuthorPastes() {
        refreshLock.lock();
        try {
            List<CachedPasteDto> topPastes = pasteRepository.findTopPopularPastes(TOP_LIMIT);

            Set<String> previousHashes = stringRedisTemplate.opsForZSet()
                    .range(TOP_AUTHOR_PASTES_KEY, 0, -1);

            String tmpZSetKey = TOP_AUTHOR_PASTES_KEY + ":tmp";
            stringRedisTemplate.delete(tmpZSetKey);

            Set<String> currentHashes = new HashSet<>(topPastes.size());
            for (CachedPasteDto paste : topPastes) {
                String hash = paste.pasteHash();
                if (hash == null || hash.isBlank()) {
                    continue;
                }
                currentHashes.add(hash);

                String json = objectMapper.writeValueAsString(paste);
                stringRedisTemplate.opsForValue().set(
                        PASTE_PAYLOAD_PREFIX + hash,
                        json,
                        PASTE_TTL
                );

                double score = paste.rating() != null ? paste.rating() : 0.0;
                stringRedisTemplate.opsForZSet().add(tmpZSetKey, hash, score);
            }

            if (!currentHashes.isEmpty()) {
                stringRedisTemplate.rename(tmpZSetKey, TOP_AUTHOR_PASTES_KEY);
            } else {
                stringRedisTemplate.delete(TOP_AUTHOR_PASTES_KEY);
            }

            if (previousHashes != null && !previousHashes.isEmpty()) {
                List<String> evictedKeys = previousHashes.stream()
                        .filter(hash -> !currentHashes.contains(hash))
                        .map(hash -> PASTE_PAYLOAD_PREFIX + hash)
                        .toList();
                if (!evictedKeys.isEmpty()) {
                    stringRedisTemplate.delete(evictedKeys);
                }
            }

            return topPastes;
        } finally {
            refreshLock.unlock();
        }
    }

    public Optional<CachedPasteDto> findPopularPasteByHash(String pasteHash) {
        if (pasteHash == null || pasteHash.isBlank()) {
            return Optional.empty();
        }

        String json;
        try {
            json = stringRedisTemplate.opsForValue()
                    .get(PASTE_PAYLOAD_PREFIX + pasteHash);
        } catch (RuntimeException e) {
            log.warn("Could not read paste {} from Redis cache: {}", pasteHash, e.getMessage());
            return Optional.empty();
        }
        if (json == null) {
            return Optional.empty();
        }

        try {
            return Optional.of(objectMapper.readValue(json, CachedPasteDto.class));
        } catch (JacksonException ignored) {
            return Optional.empty();
        }
    }

    public List<CachedPasteDto> getTopAuthorPastes(int limit) {
        if (limit <= 0) {
            return List.of();
        }

        int boundedLimit = Math.min(limit, TOP_LIMIT);
        Set<String> pasteHashes = stringRedisTemplate.opsForZSet()
                .reverseRange(TOP_AUTHOR_PASTES_KEY, 0, boundedLimit - 1);

        if (pasteHashes == null || pasteHashes.isEmpty()) {
            return reloadAndSlice(boundedLimit);
        }

        List<String> keys = pasteHashes.stream()
                .map(hash -> PASTE_PAYLOAD_PREFIX + hash)
                .toList();

        List<String> payloads = stringRedisTemplate.opsForValue().multiGet(keys);
        if (payloads == null) {
            return reloadAndSlice(boundedLimit);
        }

        List<CachedPasteDto> result = new ArrayList<>(payloads.size());
        for (String json : payloads) {
            if (json == null) {
                continue;
            }
            try {
                result.add(objectMapper.readValue(json, CachedPasteDto.class));
            } catch (JacksonException ignored) {
                // Пропускаем запись со старой или поврежденной схемой JSON
            }
        }

        if (result.isEmpty()) {
            return reloadAndSlice(boundedLimit);
        }

        return result;
    }

    public void evictByHashes(List<String> hashes) {
        if (hashes == null || hashes.isEmpty()) {
            return;
        }
        List<String> payloadKeys = hashes.stream()
                .map(hash -> PASTE_PAYLOAD_PREFIX + hash)
                .toList();
        stringRedisTemplate.delete(payloadKeys);
        stringRedisTemplate.opsForZSet().remove(TOP_AUTHOR_PASTES_KEY, hashes.toArray());
    }

    private List<CachedPasteDto> reloadAndSlice(int boundedLimit) {
        List<CachedPasteDto> loaded = cacheTopAuthorPastes();
        return loaded.subList(0, Math.min(boundedLimit, loaded.size()));
    }
}
