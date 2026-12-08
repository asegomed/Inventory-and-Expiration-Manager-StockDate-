package stockdate;

import org.junit.jupiter.api.Test;
import stockdate.persistence.entity.BatchEntity;
import stockdate.persistence.entity.CategoryEntity;
import stockdate.presentation.dto.response.BatchDTO;
import stockdate.presentation.dto.response.BatchDTO.ExpirationStatus;
import stockdate.service.factory.Factory;
import stockdate.service.strategy.BestBeforeStrategy;
import stockdate.service.strategy.Strategy;
import stockdate.service.strategy.UseByStrategy;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// TC-12: expiration status tiers at their boundary values (red = 7 days, yellow = 14 days).
class FactoryTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 8);

    private final Factory factory = new Factory(List.of(new UseByStrategy(), new BestBeforeStrategy()), 7, 14);

    @Test
    void classifiesBatchesAtEveryTierBoundary() {
        assertEquals(ExpirationStatus.EXPIRED, statusInDays(-1));
        assertEquals(ExpirationStatus.RED, statusInDays(0));
        assertEquals(ExpirationStatus.RED, statusInDays(7));
        assertEquals(ExpirationStatus.YELLOW, statusInDays(8));
        assertEquals(ExpirationStatus.YELLOW, statusInDays(14));
        assertEquals(ExpirationStatus.GREEN, statusInDays(15));
    }

    @Test
    void useByBatchStopsBeingDispatchableTheDayAfterItsDate() {
        assertTrue(dto(0, ExpirationDateType.USE_BY).dispatchable());
        assertFalse(dto(-1, ExpirationDateType.USE_BY).dispatchable());
        assertTrue(dto(-1, ExpirationDateType.BEST_BEFORE).dispatchable());
    }

    @Test
    void rejectsInvalidThresholdsAtStartup() {
        List<Strategy> strategies = List.of(new UseByStrategy(), new BestBeforeStrategy());
        assertThrows(IllegalStateException.class, () -> new Factory(strategies, -1, 14));
        assertThrows(IllegalStateException.class, () -> new Factory(strategies, 7, 7));
        assertThrows(IllegalStateException.class, () -> new Factory(List.of(new UseByStrategy()), 7, 14));
    }

    private ExpirationStatus statusInDays(int days) {
        return dto(days, ExpirationDateType.USE_BY).status();
    }

    private BatchDTO dto(int days, ExpirationDateType type) {
        BatchEntity batch = new BatchEntity("Rice", new CategoryEntity("Dry goods"), 5, "Shelf A",
                TODAY.plusDays(days), type);
        return factory.createBatchDto(batch, TODAY);
    }
}
