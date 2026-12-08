package stockdate;

import org.junit.jupiter.api.Test;
import stockdate.persistence.entity.BatchEntity;
import stockdate.persistence.entity.CategoryEntity;
import stockdate.persistence.repository.InventoryRepository;
import stockdate.presentation.dto.response.DashboardDTO;
import stockdate.service.ExpirationAlertService;
import stockdate.service.factory.Factory;
import stockdate.service.strategy.BestBeforeStrategy;
import stockdate.service.strategy.UseByStrategy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// TC-13: the cached dashboard is rebuilt after midnight even if no batch changed (UC-05, rule 1).
class DashboardDateChangeTest {

    @Test
    void rebuildsCachedDashboardWhenTheDateChanges() {
        MovableClock clock = new MovableClock(Instant.parse("2026-12-08T23:30:00Z"));
        InventoryRepository repository = mock(InventoryRepository.class);
        BatchEntity milk = new BatchEntity("Milk", new CategoryEntity("Dairy"), 4, "Fridge",
                LocalDate.of(2026, 12, 16), ExpirationDateType.USE_BY);
        when(repository.findAllByActiveTrueOrderByExpirationDateAscIdAsc()).thenReturn(List.of(milk));
        Factory factory = new Factory(List.of(new UseByStrategy(), new BestBeforeStrategy()), 7, 14);
        ExpirationAlertService service = new ExpirationAlertService(repository, factory, clock);

        DashboardDTO beforeMidnight = service.getDashboard();
        service.getDashboard();
        clock.advance(Duration.ofHours(1));
        DashboardDTO afterMidnight = service.getDashboard();

        assertEquals(1, beforeMidnight.yellowCount());
        assertEquals(0, beforeMidnight.redCount());
        assertEquals(0, afterMidnight.yellowCount());
        assertEquals(1, afterMidnight.redCount());
        verify(repository, times(2)).findAllByActiveTrueOrderByExpirationDateAscIdAsc();
    }

    private static final class MovableClock extends Clock {

        private Instant now;

        MovableClock(Instant start) {
            this.now = start;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
