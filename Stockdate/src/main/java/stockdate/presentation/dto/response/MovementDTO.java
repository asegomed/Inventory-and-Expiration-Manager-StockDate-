package stockdate.presentation.dto.response;

import stockdate.persistence.entity.MovementType;

import java.util.UUID;

public record MovementDTO(
        Long id,
        UUID batchId,
        String productName,
        MovementType type,
        int quantity,
        String reason,
        String username,
        String fullName,
        String createdAt
) {
}
