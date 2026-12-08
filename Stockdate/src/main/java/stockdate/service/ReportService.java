package stockdate.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import stockdate.persistence.entity.MovementType;
import stockdate.persistence.entity.StockMovementEntity;
import stockdate.persistence.repository.MovementRepository;
import stockdate.presentation.dto.response.ReportDTO;

import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Service
public class ReportService {

    private static final DateTimeFormatter MONTH_START_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String INVALID_MONTH = "Month must use the YYYY-MM format.";
    private final MovementRepository movementRepository;

    public ReportService(MovementRepository movementRepository) {
        this.movementRepository = movementRepository;
    }

    @Transactional(readOnly = true)
    public ReportDTO getMonthlyReport(String requestedMonth) {
        if (requestedMonth == null || requestedMonth.isBlank()) {
            throw new IllegalArgumentException(INVALID_MONTH);
        }
        YearMonth month;
        try {
            month = YearMonth.parse(requestedMonth);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException(INVALID_MONTH, exception);
        }

        String start = month.atDay(1).atStartOfDay().format(MONTH_START_FORMAT);
        String end = month.plusMonths(1).atDay(1).atStartOfDay().format(MONTH_START_FORMAT);
        List<StockMovementEntity> movements =
                movementRepository.findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(start, end);

        Map<MovementType, Long> totals = new EnumMap<>(MovementType.class);
        for (MovementType type : MovementType.values()) {
            totals.put(type, 0L);
        }
        for (StockMovementEntity movement : movements) {
            totals.merge(movement.getType(), (long) movement.getQuantity(), Long::sum);
        }

        long dispatched = totals.get(MovementType.DISPATCH);
        long discarded = totals.get(MovementType.DISCARD);
        long outgoingUnits = dispatched + discarded;
        Double wasteRate = outgoingUnits == 0
                ? null
                : discarded * 100.0 / outgoingUnits;

        return new ReportDTO(
                month.toString(),
                movements.size(),
                totals.get(MovementType.ENTRY),
                dispatched,
                discarded,
                totals.get(MovementType.ADJUSTMENT),
                wasteRate);
    }
}
