package stockdate.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import stockdate.presentation.dto.request.CreateUserRequest;
import stockdate.presentation.dto.request.UpdateUserRequest;
import stockdate.presentation.dto.response.UserDTO;
import stockdate.persistence.entity.UserEntity;
import stockdate.persistence.repository.UserRepository;

import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Set;

@Service
public class UserService implements UserDetailsService, ApplicationRunner {

    private static final Set<String> VALID_ROLES = Set.of("ADMIN", "VOLUNTEER");
    private static final String ADMIN_ROLE = "ADMIN";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminUsername;
    private final String adminPassword;

    public UserService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       @Value("${stockdate.bootstrap-admin.username:admin}") String adminUsername,
                       @Value("${stockdate.bootstrap-admin.password:ChangeMe123!}") String adminPassword) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        UserEntity account = userRepository.findByUsernameIgnoreCase(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found."));
        return User.withUsername(account.getUsername())
                .password(account.getPasswordHash())
                .roles(account.getRole())
                .disabled(!account.isActive())
                .build();
    }

    @Override
    public void run(ApplicationArguments args) {
        if (userRepository.count() == 0) {
            if (adminPassword.length() < 8) {
                throw new IllegalStateException("The bootstrap admin password must be at least 8 characters.");
            }
            userRepository.save(new UserEntity(
                    adminUsername,
                    "StockDate Administrator",
                    passwordEncoder.encode(adminPassword),
                    ADMIN_ROLE,
                    true));
        }
    }

    @Transactional(readOnly = true)
    public List<UserDTO> getUsers() {
        return userRepository.findAll().stream()
                .sorted((first, second) -> first.getUsername().compareToIgnoreCase(second.getUsername()))
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public UserDTO createUser(CreateUserRequest request) {
        String username = request.username().trim();
        if (userRepository.findByUsernameIgnoreCase(username).isPresent()) {
            throw new IllegalArgumentException("Username is already registered.");
        }
        String role = validateRole(request.role());
        UserEntity user = new UserEntity(username, request.fullName().trim(),
                passwordEncoder.encode(request.password()), role, true);
        return toDto(userRepository.save(user));
    }

    @Transactional
    public UserDTO updateUser(long id, UpdateUserRequest request, String actingUsername) {
        UserEntity user = userRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("User not found."));
        String role = validateRole(request.role());
        boolean active = request.active();

        checkSelfChange(user, role, active, actingUsername);
        checkLastActiveAdmin(user, role, active);

        user.update(request.fullName().trim(), role, active, encodeOptionalPassword(request.password()));
        return toDto(userRepository.save(user));
    }

    // UC-08 4b: an admin cannot deactivate their own account or change their own role.
    private static void checkSelfChange(UserEntity user, String newRole, boolean newActive, String actingUsername) {
        if (!user.getUsername().equals(actingUsername)) {
            return;
        }
        if (!newActive) {
            throw new IllegalArgumentException("You cannot deactivate your own account.");
        }
        if (!newRole.equals(user.getRole())) {
            throw new IllegalArgumentException("You cannot change your own role.");
        }
    }

    // UC-08 4c: at least one active ADMIN account must exist at all times.
    private void checkLastActiveAdmin(UserEntity user, String newRole, boolean newActive) {
        boolean isActiveAdmin = user.isActive() && ADMIN_ROLE.equals(user.getRole());
        boolean losesAdminAccess = !newActive || !ADMIN_ROLE.equals(newRole);
        if (isActiveAdmin && losesAdminAccess && userRepository.countByRoleAndActiveTrue(ADMIN_ROLE) <= 1) {
            throw new IllegalArgumentException("The last active admin cannot be deactivated or demoted.");
        }
    }

    // A blank password in the edit form means "keep the current one".
    private String encodeOptionalPassword(String password) {
        return password == null || password.isBlank() ? null : passwordEncoder.encode(password);
    }

    private String validateRole(String role) {
        String normalizedRole = role.trim().toUpperCase(Locale.ROOT);
        if (!VALID_ROLES.contains(normalizedRole)) {
            throw new IllegalArgumentException("Role must be ADMIN or VOLUNTEER.");
        }
        return normalizedRole;
    }

    private UserDTO toDto(UserEntity user) {
        return new UserDTO(user.getId(), user.getUsername(), user.getFullName(), user.getRole(), user.isActive());
    }
}
