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
import pet.project.dto.PasteCreateDto;
import pet.project.dto.PasteViewDto;
import pet.project.exception.PasteNotFoundException;
import pet.project.mapper.PasteCreateMapper;
import pet.project.mapper.PasteViewMapper;
import pet.project.storage_pastes.LocalDriveService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class PasteService {
    private final PasteCreateMapper pasteCreateMapper;
    private final PasteViewMapper pasteViewMapper;
    private final PasteRepository pasteRepository;
    private final LocalDriveService localDriveService;
    private final RedisTemplate<String, Long> redisPasteViews;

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

    @Transactional
    public PasteViewDto findByHash(String hash) {
        Paste paste;
        try {
            paste = pasteRepository.findByHash(hash).orElseThrow();
        }catch (Exception e){
            log.info("Paste with hash {} not found", hash);
            throw new PasteNotFoundException("Paste not found %s".formatted(hash));
        }

        PasteViewDto pasteViewDto = pasteViewMapper.mapFrom(paste);
        String textPaste = localDriveService.downloadPasteFromDrive(pasteViewDto.getHash());
        pasteViewDto.setPaste(textPaste);

        Long currentRedisViews = redisPasteViews.opsForValue().increment("views:" + hash);
        String totalViews = String.valueOf((paste.getViews() != null ? paste.getViews() : 0) + (currentRedisViews != null ? currentRedisViews : 0));
        pasteViewDto.setViews(totalViews);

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
    public void deletedAllExpiredPastes(){
        List<String> pastesHash = pasteRepository.deleteAllExpiredPastes();

        for (String pasteHash : pastesHash) {
            localDriveService.deletePasteFromDrive(pasteHash);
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