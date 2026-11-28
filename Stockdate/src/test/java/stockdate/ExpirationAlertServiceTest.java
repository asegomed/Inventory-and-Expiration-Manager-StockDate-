package stockdate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import stockdate.persistence.entity.BatchEntity;
import stockdate.persistence.entity.CategoryEntity;
import stockdate.persistence.repository.InventoryRepository;
import stockdate.presentation.dto.response.BatchDTO;
import stockdate.service.ExpirationAlertService;
import stockdate.service.factory.Factory;
import stockdate.service.strategy.BestBeforeStrategy;
import stockdate.service.strategy.UseByStrategy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExpirationAlertServiceTest {

    private InventoryRepository inventoryRepository;
    private ExpirationAlertService alertService;
    private final LocalDate today = LocalDate.of(2026, 3, 10);

    @BeforeEach
    void setUp() {
        inventoryRepository = mock(InventoryRepository.class);
        Factory factory = new Factory(List.of(new UseByStrategy(), new BestBeforeStrategy()), 7, 14);
        alertService = new ExpirationAlertService(inventoryRepository, factory,
                Clock.fixed(Instant.parse("2026-03-10T12:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void countsStatusesPinsUrgentBatchesAndSelectsNextNonExpiredBatch() {
        List<BatchEntity> batches = List.of(
                batch("Expired", today.minusDays(1)),
                batch("Red", today.plusDays(2)),
                batch("Yellow", today.plusDays(10)),
                batch("Green", today.plusDays(20)));
        when(inventoryRepository.findAllByActiveTrueOrderByExpirationDateAscIdAsc()).thenReturn(batches);

        var dashboard = alertService.getDashboard();

        assertEquals(1, dashboard.expiredCount());
        assertEquals(1, dashboard.redCount());
        assertEquals(1, dashboard.yellowCount());
        assertEquals(1, dashboard.greenCount());
        assertEquals(List.of("Expired", "Red"),
                dashboard.pinnedBatches().stream().map(BatchDTO::productName).toList());
        assertEquals("Red", dashboard.nextExpiring().productName());
        verify(inventoryRepository).findAllByActiveTrueOrderByExpirationDateAscIdAsc();
    }

    @Test
    void cachesDashboardUntilInventoryChanges() {
        when(inventoryRepository.findAllByActiveTrueOrderByExpirationDateAscIdAsc())
                .thenReturn(List.of(batch("Green", today.plusDays(20))));

        var first = alertService.getDashboard();
        var second = alertService.getDashboard();

        assertSame(first, second);
        verify(inventoryRepository).findAllByActiveTrueOrderByExpirationDateAscIdAsc();
        alertService.onStockChanged();
        assertNotSame(first, alertService.getDashboard());
    }

    @Test
    void returnsNoNextExpirationWhenInventoryIsEmptyOrOnlyExpired() {
        when(inventoryRepository.findAllByActiveTrueOrderByExpirationDateAscIdAsc())
                .thenReturn(List.of()).thenReturn(List.of(batch("Expired", today.minusDays(2))));

        assertNull(alertService.getDashboard().nextExpiring());
        alertService.onStockChanged();
        assertNull(alertService.getDashboard().nextExpiring());
    }

    private BatchEntity batch(String name, LocalDate expirationDate) {
        return new BatchEntity(name, new CategoryEntity("Dry goods"), 2, "Shelf 1",
                expirationDate, ExpirationDateType.USE_BY);
    }
}
