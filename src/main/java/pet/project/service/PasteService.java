package pet.project.service;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import pet.project.database.entity.Paste;
import pet.project.database.entity.User;
import pet.project.database.repository.PasteRepository;
import pet.project.dto.CachedPasteDto;
import pet.project.dto.PasteCreateDto;
import pet.project.dto.PasteViewDto;
import pet.project.exception.PasteNotFoundException;
import pet.project.mapper.PasteCreateMapper;
import pet.project.mapper.PasteViewMapper;
import pet.project.storage_pastes.LocalDriveService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class PasteService {
    private final PasteCreateMapper pasteCreateMapper;
    private final PasteViewMapper pasteViewMapper;
    private final PasteRepository pasteRepository;
    private final LocalDriveService localDriveService;
    private final RedisTemplate<String, Long> redisPasteViews;
    private final CachedPasteService cachedPasteService;

    @Transactional
    public Paste save(PasteCreateDto pasteCreateDto, User user) {
        Paste paste = pasteCreateMapper.mapFrom(pasteCreateDto);
        paste.setUser(user);

        String pasteHash = localDriveService.uploadPasteToDrive(pasteCreateDto.getPaste());
        paste.setPasteHash(pasteHash);

        try {
            return pasteRepository.save(paste);
        } catch (Exception e) {
            log.error("Paste save error", e);
            throw new RuntimeException("Could not save paste", e);
        }
    }

    public PasteViewDto findByHash(String hash) {
        Optional<CachedPasteDto> cachedOpt = cachedPasteService.findPopularPasteByHash(hash);

        PasteViewDto pasteViewDto;
        long baseViews;
        if (cachedOpt.isPresent()) {
            CachedPasteDto cached = cachedOpt.get();
            pasteViewDto = pasteViewMapper.mapFrom(cached);
            baseViews = cached.views() != null ? cached.views() : 0L;
        } else {
            Paste paste = pasteRepository.findByHash(hash)
                    .orElseThrow(() -> {
                        log.info("Paste with hash {} not found", hash);
                        return new PasteNotFoundException("Paste not found %s".formatted(hash));
                    });
            pasteViewDto = pasteViewMapper.mapFrom(paste);
            baseViews = paste.getViews() != null ? paste.getViews() : 0L;
        }

        String textPaste = localDriveService.downloadPasteFromDrive(hash);
        pasteViewDto.setPaste(textPaste);

        Long currentRedisViews = redisPasteViews.opsForValue().increment("views:" + hash);
        long totalViews = baseViews + (currentRedisViews != null ? currentRedisViews : 0L);
        pasteViewDto.setViews(String.valueOf(totalViews));

        return pasteViewDto;
    }

    @Scheduled(fixedDelay = 330000)
    public void synchronizeViews() {
        ScanOptions options = ScanOptions.scanOptions().match("views:*").count(100).build();

        try (Cursor<String> cursor = redisPasteViews.scan(options)) {
            Map<String, Long> viewsMap = new HashMap<>();
            Map<String, Long> snapshottedViews = new HashMap<>();

            while (cursor.hasNext()) {
                String key = cursor.next();

                Long views = redisPasteViews.opsForValue().getAndDelete(key);

                if (views != null && views > 0) {
                    String hash = key.substring(6);
                    viewsMap.put(hash, views);
                    snapshottedViews.put(key, views);
                }
            }

            if (!viewsMap.isEmpty()) {
                log.info("Starting accurate sync of {} items", viewsMap.size());
                try {
                    pasteRepository.updateViewsBatch(viewsMap);
                    cachedPasteService.cacheTopAuthorPastes();
                    log.info("Sync finished successfully");
                } catch (Exception e) {
                    log.error("Failed to sync views to DB. Rolling back to Redis!", e);

                    snapshottedViews.forEach((key, views) -> redisPasteViews.opsForValue().increment(key, views));
                }
            }
        } catch (Exception e) {
            log.error("Error during Redis scan", e);
        }
    }

    @Transactional
    @Scheduled(fixedDelay = 60 * 1000)
    public void deletedAllExpiredPastes() {
        List<String> pastesHash = pasteRepository.deleteAllExpiredPastes();

        for (String pasteHash : pastesHash) {
            localDriveService.deletePasteFromDrive(pasteHash);
        }

        if (!pastesHash.isEmpty()) {
            cachedPasteService.evictByHashes(pastesHash);
        }

        log.info("Expired pastes were cleared");
    }

    @Transactional
    public List<PasteViewDto> getPublicPastes(int pageNumber, int pageSize) {
        List<Paste> pastes = pasteRepository.getPublicPastes(pageNumber, pageSize);

        return pastes.stream()
                .map(pasteViewMapper::mapFrom)
                .toList();
    }

    @Transactional
    public List<PasteViewDto> getAuthorPastes(Long userId, int pageNumber, int pageSize) {
        List<Paste> pastes = pasteRepository.getAuthorPastes(userId, pageNumber, pageSize);

        return pastes.stream()
                .map(pasteViewMapper::mapFrom)
                .toList();
    }
}