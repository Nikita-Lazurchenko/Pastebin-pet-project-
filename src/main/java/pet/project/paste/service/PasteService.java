package pet.project.paste.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pet.project.analytics.service.CachedPasteService;
import pet.project.paste.domain.Paste;
import pet.project.paste.repository.PasteRepository;
import pet.project.paste.dto.CachedPasteDto;
import pet.project.paste.dto.PasteCreateDto;
import pet.project.paste.dto.PasteViewDto;
import pet.project.paste.exception.PasteNotFoundException;
import pet.project.paste.mapper.PasteCreateMapper;
import pet.project.paste.mapper.PasteViewMapper;
import pet.project.paste.storage.PasteContentStore;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class PasteService {
    private static final String VIEWS_KEY_PREFIX = "views:";

    private final PasteCreateMapper pasteCreateMapper;
    private final PasteViewMapper pasteViewMapper;
    private final PasteRepository pasteRepository;
    private final PasteContentStore pasteContentStore;
    private final RedisTemplate<String, Long> redisPasteViews;
    private final CachedPasteService cachedPasteService;

    @Transactional
    public Paste save(PasteCreateDto pasteCreateDto, Long authorId, String authorUsername) {
        Paste paste = pasteCreateMapper.mapFrom(pasteCreateDto);
        paste.setAuthorId(authorId);
        paste.setAuthorUsername(authorUsername);

        String pasteHash = pasteContentStore.store(pasteCreateDto.getPaste());
        paste.setPasteHash(pasteHash);
        registerRollbackFileCleanup(pasteHash);

        try {
            return pasteRepository.save(paste);
        } catch (RuntimeException e) {
            log.error("Paste save error for hash {}", pasteHash, e);
            cleanupFileQuietly(pasteHash);
            throw new RuntimeException("Could not save paste", e);
        }
    }

    /**
     * Возвращает пасту без увеличения счётчика просмотров.
     * Просмотр учитывается отдельно через {@link #registerView(PasteViewDto)} только после проверки доступа.
     */
    @Transactional(readOnly = true)
    public PasteViewDto findByHash(String hash) {
        Optional<CachedPasteDto> cachedOpt = cachedPasteService.findPopularPasteByHash(hash);

        if (cachedOpt.isPresent()) {
            CachedPasteDto cached = cachedOpt.get();
            if (isExpired(cached.deletedAt())) {
                evictExpiredQuietly(hash);
                throw pasteNotFound(hash);
            }
            PasteViewDto pasteViewDto = pasteViewMapper.mapFrom(cached);
            pasteViewDto.setPaste(pasteContentStore.load(hash));
            return pasteViewDto;
        }

        Paste paste = pasteRepository.findByHash(hash)
                .filter(found -> !isExpired(found.getDeletedAt()))
                .orElseThrow(() -> {
                    log.info("Active paste with hash {} not found", hash);
                    return pasteNotFound(hash);
                });

        PasteViewDto pasteViewDto = pasteViewMapper.mapFrom(paste);
        pasteViewDto.setPaste(pasteContentStore.load(paste.getPasteHash()));
        return pasteViewDto;
    }

    /**
     * Учитывает просмотр в Redis. При недоступности Redis паста всё равно показывается
     * с количеством просмотров из БД или кэша.
     */
    public void registerView(PasteViewDto pasteViewDto) {
        long baseViews = parseViews(pasteViewDto.getViews());
        try {
            Long currentRedisViews = redisPasteViews.opsForValue().increment(VIEWS_KEY_PREFIX + pasteViewDto.getHash());
            long totalViews = baseViews + (currentRedisViews != null ? currentRedisViews : 0L);
            pasteViewDto.setViews(String.valueOf(totalViews));
        } catch (RuntimeException e) {
            log.warn("Could not increment views in Redis for paste {}: {}", pasteViewDto.getHash(), e.getMessage());
        }
    }

    @Scheduled(fixedDelay = 330000)
    public void synchronizeViews() {
        ScanOptions options = ScanOptions.scanOptions().match(VIEWS_KEY_PREFIX + "*").count(100).build();
        Map<String, Long> viewsMap = new HashMap<>();
        Map<String, Long> snapshottedViews = new HashMap<>();
        boolean persisted = false;

        try {
            try (Cursor<String> cursor = redisPasteViews.scan(options)) {
                while (cursor.hasNext()) {
                    String key = cursor.next();
                    Long views = redisPasteViews.opsForValue().getAndDelete(key);

                    if (views != null && views > 0) {
                        String hash = key.substring(VIEWS_KEY_PREFIX.length());
                        viewsMap.put(hash, views);
                        snapshottedViews.put(key, views);
                    }
                }
            }

            if (viewsMap.isEmpty()) {
                return;
            }

            log.info("Starting accurate sync of {} items", viewsMap.size());
            try {
                pasteRepository.updateViewsBatch(viewsMap);
                persisted = true;
            } catch (RuntimeException e) {
                log.error("Failed to sync views to DB. Rolling back counters to Redis", e);
                restoreViews(snapshottedViews);
                return;
            }

            // Кэш обновляется только после успешного коммита просмотров в БД.
            // Его ошибка не должна приводить к повторному добавлению уже сохранённых просмотров.
            try {
                cachedPasteService.cacheTopAuthorPastes();
                log.info("Sync finished successfully");
            } catch (RuntimeException e) {
                log.error("Views were saved to DB, but refreshing popular pastes cache failed", e);
            }
        } catch (RuntimeException e) {
            log.error("Error during Redis scan", e);
            if (!persisted) {
                restoreViews(snapshottedViews);
            }
        }
    }

    @Transactional
    @Scheduled(fixedDelay = 60 * 1000)
    public void deletedAllExpiredPastes() {
        List<String> pastesHash = pasteRepository.deleteAllExpiredPastes();
        if (pastesHash.isEmpty()) {
            return;
        }

        // Файлы и кэш очищаются только после успешного коммита удаления записей из БД.
        Runnable cleanup = () -> {
            for (String pasteHash : pastesHash) {
                try {
                    pasteContentStore.delete(pasteHash);
                } catch (RuntimeException e) {
                    log.error("Could not delete file for expired paste {}", pasteHash, e);
                }
            }
            try {
                cachedPasteService.evictByHashes(pastesHash);
            } catch (RuntimeException e) {
                log.error("Could not evict expired pastes from Redis cache", e);
            }
        };

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    cleanup.run();
                }
            });
        } else {
            cleanup.run();
        }

        log.info("Expired pastes were cleared: {}", pastesHash.size());
    }

    @Transactional(readOnly = true)
    public List<PasteViewDto> getPublicPastes(int pageNumber, int pageSize) {
        List<Paste> pastes = pasteRepository.getPublicPastes(pageNumber, pageSize);

        return pastes.stream()
                .map(pasteViewMapper::mapFrom)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PasteViewDto> getAuthorPastes(Long userId, int pageNumber, int pageSize) {
        List<Paste> pastes = pasteRepository.getAuthorPastes(userId, pageNumber, pageSize);

        return pastes.stream()
                .map(pasteViewMapper::mapFrom)
                .toList();
    }

    private void registerRollbackFileCleanup(String pasteHash) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    cleanupFileQuietly(pasteHash);
                }
            }
        });
    }

    private void cleanupFileQuietly(String pasteHash) {
        try {
            pasteContentStore.delete(pasteHash);
        } catch (RuntimeException e) {
            log.warn("Could not clean up file for hash {}", pasteHash, e);
        }
    }

    private void evictExpiredQuietly(String hash) {
        try {
            cachedPasteService.evictByHashes(List.of(hash));
        } catch (RuntimeException e) {
            log.warn("Could not evict expired paste {} from Redis cache: {}", hash, e.getMessage());
        }
    }

    private void restoreViews(Map<String, Long> snapshottedViews) {
        snapshottedViews.forEach((key, views) -> {
            try {
                redisPasteViews.opsForValue().increment(key, views);
            } catch (RuntimeException e) {
                log.error("Failed to restore Redis view counter {} by {}", key, views, e);
            }
        });
    }

    private boolean isExpired(Instant expiresAt) {
        return expiresAt == null || !expiresAt.isAfter(Instant.now());
    }

    private boolean isExpired(LocalDateTime expiresAt) {
        return expiresAt == null || !expiresAt.isAfter(LocalDateTime.now());
    }

    private long parseViews(String views) {
        try {
            return views != null ? Math.max(0L, Long.parseLong(views)) : 0L;
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private PasteNotFoundException pasteNotFound(String hash) {
        return new PasteNotFoundException("Paste not found %s".formatted(hash));
    }
}
