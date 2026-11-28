package stockdate.presentation.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import stockdate.persistence.entity.DiscardReason;

import java.util.UUID;

public record DiscardRequest(
        @NotNull UUID batchId,
        @NotNull @Positive Integer quantity,
        @NotNull DiscardReason reason
) {
}
