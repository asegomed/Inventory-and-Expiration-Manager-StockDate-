package stockdate.presentation.dto.response;

public record UserDTO(
        Long id,
        String username,
        String fullName,
        String role,
        boolean active
) {
}
