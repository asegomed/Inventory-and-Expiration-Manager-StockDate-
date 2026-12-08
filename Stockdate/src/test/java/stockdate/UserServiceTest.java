package stockdate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import stockdate.persistence.entity.UserEntity;
import stockdate.persistence.repository.UserRepository;
import stockdate.presentation.dto.request.CreateUserRequest;
import stockdate.presentation.dto.request.UpdateUserRequest;
import stockdate.presentation.dto.response.UserDTO;
import stockdate.service.UserService;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// UC-08 business rules (user management).
class UserServiceTest {

    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;
    private UserService userService;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        userService = new UserService(userRepository, passwordEncoder, "admin", "ChangeMe123!");
        when(passwordEncoder.encode(anyString())).thenReturn("new-hash");
        when(userRepository.save(any(UserEntity.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void createsUserWithHashedPasswordAndNormalizedRole() {
        UserDTO created = userService.createUser(
                new CreateUserRequest(" vol1 ", "Volunteer One", " volunteer ", "password123"));

        assertEquals("vol1", created.username());
        assertEquals("VOLUNTEER", created.role());
        verify(passwordEncoder).encode("password123");
    }

    @Test
    void rejectsDuplicateUsername() {
        when(userRepository.findByUsernameIgnoreCase("vol1"))
                .thenReturn(Optional.of(user("vol1", "VOLUNTEER", true)));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () ->
                userService.createUser(new CreateUserRequest("vol1", "Someone", "VOLUNTEER", "password123")));

        assertEquals("Username is already registered.", error.getMessage());
    }

    @Test
    void rejectsUnknownRole() {
        assertThrows(IllegalArgumentException.class, () ->
                userService.createUser(new CreateUserRequest("vol2", "Someone", "MANAGER", "password123")));
    }

    @Test
    void adminCannotDeactivateOwnAccount() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(user("admin", "ADMIN", true)));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () ->
                userService.updateUser(1L, new UpdateUserRequest("Admin", "ADMIN", false, null), "admin"));

        assertEquals("You cannot deactivate your own account.", error.getMessage());
    }

    @Test
    void adminCannotChangeOwnRole() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(user("admin", "ADMIN", true)));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () ->
                userService.updateUser(1L, new UpdateUserRequest("Admin", "VOLUNTEER", true, null), "admin"));

        assertEquals("You cannot change your own role.", error.getMessage());
    }

    @Test
    void lastActiveAdminCannotBeDemoted() {
        when(userRepository.findById(2L)).thenReturn(Optional.of(user("admin2", "ADMIN", true)));
        when(userRepository.countByRoleAndActiveTrue("ADMIN")).thenReturn(1L);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () ->
                userService.updateUser(2L, new UpdateUserRequest("Admin Two", "VOLUNTEER", true, null), "admin"));

        assertEquals("The last active admin cannot be deactivated or demoted.", error.getMessage());
    }

    @Test
    void adminCanBeDemotedWhenAnotherActiveAdminExists() {
        when(userRepository.findById(2L)).thenReturn(Optional.of(user("admin2", "ADMIN", true)));
        when(userRepository.countByRoleAndActiveTrue("ADMIN")).thenReturn(2L);

        UserDTO updated = userService.updateUser(2L,
                new UpdateUserRequest("Admin Two", "VOLUNTEER", true, null), "admin");

        assertEquals("VOLUNTEER", updated.role());
    }

    @Test
    void blankPasswordKeepsCurrentHash() {
        UserEntity volunteer = user("vol1", "VOLUNTEER", true);
        when(userRepository.findById(3L)).thenReturn(Optional.of(volunteer));

        UserDTO updated = userService.updateUser(3L,
                new UpdateUserRequest("Volunteer One", "VOLUNTEER", false, null), "admin");

        assertFalse(updated.active());
        assertEquals("old-hash", volunteer.getPasswordHash());
        verify(passwordEncoder, never()).encode(anyString());
    }

    private static UserEntity user(String username, String role, boolean active) {
        return new UserEntity(username, username + " name", "old-hash", role, active);
    }
}
