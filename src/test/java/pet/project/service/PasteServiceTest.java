package pet.project.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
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

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PasteServiceTest {

    @Mock
    private PasteCreateMapper pasteCreateMapper;
    @Mock
    private PasteViewMapper pasteViewMapper;
    @Mock
    private PasteRepository pasteRepository;
    @Mock
    private LocalDriveService localDriveService;
    @Mock
    private RedisTemplate<String, Long> redisPasteViews;
    @Mock
    private ValueOperations<String, Long> valueOperations;
    @Mock
    private CachedPasteService cachedPasteService;
    @Mock
    private Cursor<String> redisCursor;

    @InjectMocks
    private PasteService pasteService;

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("Сохранение пасты записывает файл, привязывает пользователя и возвращает сохранённую сущность")
    void save_Success() {
        PasteCreateDto dto = new PasteCreateDto();
        dto.setPaste("hello");
        User user = User.builder().id(10L).username("alice").build();
        Paste mapped = new Paste();
        when(pasteCreateMapper.mapFrom(dto)).thenReturn(mapped);
        when(localDriveService.uploadPasteToDrive("hello")).thenReturn("paste-hash");
        when(pasteRepository.save(mapped)).thenReturn(mapped);

        Paste result = pasteService.save(dto, user);

        assertSame(mapped, result);
        assertEquals("paste-hash", mapped.getPasteHash());
        assertSame(user, mapped.getUser());
        assertTrue(user.getPastes().contains(mapped));
        verify(pasteRepository).save(mapped);
        verify(localDriveService, never()).deletePasteFromDrive(anyString());
    }

    @Test
    @DisplayName("При ошибке сохранения в БД созданный файл удаляется")
    void save_RepositoryFailure_DeletesOrphanFile() {
        PasteCreateDto dto = new PasteCreateDto();
        dto.setPaste("hello");
        User user = User.builder().id(10L).username("alice").build();
        Paste mapped = new Paste();
        when(pasteCreateMapper.mapFrom(dto)).thenReturn(mapped);
        when(localDriveService.uploadPasteToDrive("hello")).thenReturn("paste-hash");
        when(pasteRepository.save(mapped)).thenThrow(new RuntimeException("database is down"));

        RuntimeException exception = assertThrows(RuntimeException.class, () -> pasteService.save(dto, user));

        assertEquals("Could not save paste", exception.getMessage());
        assertEquals("database is down", exception.getCause().getMessage());
        verify(localDriveService).deletePasteFromDrive("paste-hash");
    }

    @Test
    @DisplayName("Поиск существующей активной пасты не увеличивает просмотры")
    void findByHash_ExistingPaste_DoesNotRegisterView() {
        Paste paste = Paste.builder()
                .pasteHash("abc")
                .deletedAt(LocalDateTime.now().plusDays(1))
                .build();
        PasteViewDto dto = PasteViewDto.builder().hash("abc").views("7").build();
        when(cachedPasteService.findPopularPasteByHash("abc")).thenReturn(Optional.empty());
        when(pasteRepository.findByHash("abc")).thenReturn(Optional.of(paste));
        when(pasteViewMapper.mapFrom(paste)).thenReturn(dto);
        when(localDriveService.downloadPasteFromDrive("abc")).thenReturn("secret text");

        PasteViewDto result = pasteService.findByHash("abc");

        assertEquals("secret text", result.getPaste());
        assertEquals("7", result.getViews());
        verifyNoInteractions(redisPasteViews);
    }

    @Test
    @DisplayName("Отсутствующая паста приводит к PasteNotFoundException, а не к исключению JPA")
    void findByHash_MissingPaste_ThrowsPasteNotFound() {
        when(cachedPasteService.findPopularPasteByHash("missing")).thenReturn(Optional.empty());
        when(pasteRepository.findByHash("missing")).thenReturn(Optional.empty());

        assertThrows(PasteNotFoundException.class, () -> pasteService.findByHash("missing"));
        verifyNoInteractions(localDriveService);
    }

    @Test
    @DisplayName("Истёкшая паста из БД не отдаётся и не читается с диска")
    void findByHash_ExpiredDatabasePaste_ThrowsPasteNotFound() {
        Paste expired = Paste.builder()
                .pasteHash("old")
                .deletedAt(LocalDateTime.now().minusMinutes(1))
                .build();
        when(cachedPasteService.findPopularPasteByHash("old")).thenReturn(Optional.empty());
        when(pasteRepository.findByHash("old")).thenReturn(Optional.of(expired));

        assertThrows(PasteNotFoundException.class, () -> pasteService.findByHash("old"));
        verifyNoInteractions(localDriveService);
    }

    @Test
    @DisplayName("Истёкшая паста из кэша удаляется из кэша и не отдаётся")
    void findByHash_ExpiredCachedPaste_EvictsAndThrows() {
        CachedPasteDto cached = new CachedPasteDto(1L, "cached", "CODE", "", "DAY", "PUBLIC",
                Instant.now().minusSeconds(7200), Instant.now().minusSeconds(60),
                "title", 5L, 9.0, 1L, "alice");
        when(cachedPasteService.findPopularPasteByHash("cached")).thenReturn(Optional.of(cached));

        assertThrows(PasteNotFoundException.class, () -> pasteService.findByHash("cached"));

        verify(cachedPasteService).evictByHashes(List.of("cached"));
        verifyNoInteractions(localDriveService);
        verifyNoInteractions(pasteRepository);
    }

    @Test
    @DisplayName("Учёт просмотра добавляет счётчик Redis к базовому значению")
    void registerView_Success() {
        PasteViewDto dto = PasteViewDto.builder().hash("abc").views("10").build();
        when(redisPasteViews.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment("views:abc")).thenReturn(3L);

        pasteService.registerView(dto);

        assertEquals("13", dto.getViews());
    }

    @Test
    @DisplayName("При недоступности Redis просмотр не ломает показ пасты")
    void registerView_RedisFailure_KeepsBaseViews() {
        PasteViewDto dto = PasteViewDto.builder().hash("abc").views("10").build();
        when(redisPasteViews.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment("views:abc")).thenThrow(new RuntimeException("redis is down"));

        pasteService.registerView(dto);

        assertEquals("10", dto.getViews());
    }

    @Test
    @DisplayName("При ошибке обновления кэша уже сохранённые в БД просмотры не возвращаются в Redis")
    void synchronizeViews_CacheFailureAfterDbCommit_DoesNotRestoreCounters() {
        prepareSingleViewCounter("abc", 5L);
        when(cachedPasteService.cacheTopAuthorPastes()).thenThrow(new RuntimeException("cache is down"));

        pasteService.synchronizeViews();

        verify(pasteRepository).updateViewsBatch(Map.of("abc", 5L));
        verify(valueOperations, never()).increment(anyString(), anyLong());
    }

    @Test
    @DisplayName("При ошибке обновления БД счётчики просмотров возвращаются в Redis")
    void synchronizeViews_DbFailure_RestoresCounters() {
        prepareSingleViewCounter("abc", 5L);
        doThrow(new RuntimeException("database is down"))
                .when(pasteRepository).updateViewsBatch(anyMap());

        pasteService.synchronizeViews();

        verify(valueOperations).increment("views:abc", 5L);
        verify(cachedPasteService, never()).cacheTopAuthorPastes();
    }

    @Test
    @DisplayName("Файлы истёкших паст удаляются только после коммита транзакции")
    void deletedAllExpiredPastes_DeletesFilesAfterCommit() {
        when(pasteRepository.deleteAllExpiredPastes()).thenReturn(List.of("expired-1", "expired-2"));
        TransactionSynchronizationManager.initSynchronization();

        pasteService.deletedAllExpiredPastes();

        verify(localDriveService, never()).deletePasteFromDrive(anyString());
        verify(cachedPasteService, never()).evictByHashes(any());

        List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
        assertEquals(1, synchronizations.size());
        synchronizations.get(0).afterCommit();

        verify(localDriveService, times(1)).deletePasteFromDrive("expired-1");
        verify(localDriveService, times(1)).deletePasteFromDrive("expired-2");
        verify(cachedPasteService).evictByHashes(List.of("expired-1", "expired-2"));
    }

    private void prepareSingleViewCounter(String hash, long views) {
        when(redisPasteViews.scan(any(ScanOptions.class))).thenReturn(redisCursor);
        when(redisCursor.hasNext()).thenReturn(true, false);
        when(redisCursor.next()).thenReturn("views:" + hash);
        when(redisPasteViews.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.getAndDelete("views:" + hash)).thenReturn(views);
    }
}
