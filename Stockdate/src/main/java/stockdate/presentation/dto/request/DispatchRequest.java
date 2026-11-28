package stockdate.presentation.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record DispatchRequest(
        @NotNull @Positive Integer quantity,
        String overrideReason
) {
}
