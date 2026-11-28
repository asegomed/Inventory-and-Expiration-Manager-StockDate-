package stockdate.presentation.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateUserRequest(
        @NotBlank @Size(max = 100) String fullName,
        @NotBlank String role,
        @NotNull Boolean active,
        @Size(min = 8, max = 72) String password
) {
}
