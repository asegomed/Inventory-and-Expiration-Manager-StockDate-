package stockdate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import stockdate.persistence.entity.BatchEntity;
import stockdate.persistence.entity.CategoryEntity;
import stockdate.persistence.entity.MovementType;
import stockdate.persistence.entity.StockMovementEntity;
import stockdate.persistence.entity.UserEntity;
import stockdate.persistence.repository.MovementRepository;
import stockdate.service.ReportService;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReportServiceTest {

    private MovementRepository movementRepository;
    private ReportService reportService;

    @BeforeEach
    void setUp() {
        movementRepository = mock(MovementRepository.class);
        reportService = new ReportService(movementRepository);
    }

    @Test
    void reportsMonthlyMovementTotalsAndWasteRate() {
        BatchEntity batch = new BatchEntity("Rice", new CategoryEntity("Dry goods"), 20,
                "Shelf 1", java.time.LocalDate.of(2027, 1, 1), ExpirationDateType.USE_BY);
        UserEntity user = new UserEntity("volunteer", "Test Volunteer", "hash", "VOLUNTEER", true);
        when(movementRepository.findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                "2026-03-01 00:00:00", "2026-04-01 00:00:00"))
                .thenReturn(List.of(
                        movement(batch, user, MovementType.ENTRY, 20),
                        movement(batch, user, MovementType.DISPATCH, 5),
                        movement(batch, user, MovementType.DISCARD, 3),
                        movement(batch, user, MovementType.ADJUSTMENT, 2)));

        var report = reportService.getMonthlyReport("2026-03");

        assertEquals("2026-03", report.month());
        assertEquals(4, report.movementCount());
        assertEquals(20, report.entries());
        assertEquals(5, report.dispatched());
        assertEquals(3, report.discarded());
        assertEquals(2, report.adjustments());
        assertEquals(37.5, report.wasteRatePercent());
    }

    @Test
    void returnsNullWasteRateWhenThereAreNoOutgoingMovements() {
        when(movementRepository.findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                "2026-03-01 00:00:00", "2026-04-01 00:00:00")).thenReturn(List.of());

        var report = reportService.getMonthlyReport("2026-03");

        assertEquals(0, report.movementCount());
        assertEquals(0, report.entries());
        assertNull(report.wasteRatePercent());
    }

    @Test
    void rejectsMalformedAndMissingMonth() {
        assertThrows(IllegalArgumentException.class, () -> reportService.getMonthlyReport("March 2026"));
        assertThrows(IllegalArgumentException.class, () -> reportService.getMonthlyReport(null));
        verify(movementRepository, org.mockito.Mockito.never())
                .findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                        org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
    }

    private StockMovementEntity movement(BatchEntity batch, UserEntity user, MovementType type, int quantity) {
        return new StockMovementEntity(batch, user, type, quantity, null);
    }
}
