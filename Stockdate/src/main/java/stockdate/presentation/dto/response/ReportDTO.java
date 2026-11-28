package stockdate.presentation.dto.response;

public record ReportDTO(
        String month,
        long movementCount,
        long entries,
        long dispatched,
        long discarded,
        long adjustments,
        Double wasteRatePercent
) {
}
