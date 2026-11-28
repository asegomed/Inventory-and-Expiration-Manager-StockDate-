package stockdate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import stockdate.persistence.entity.UserEntity;
import stockdate.persistence.repository.UserRepository;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

class DeactivatedAccountLoginTest extends NfrIntegrationTestSupport {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    @Test
    void deactivatedAccountGetsSpecificLoginMessageRedirect() throws Exception {
        userRepository.save(new UserEntity(
                "deactivated-user-correct-password",
                "Deactivated User",
                passwordEncoder.encode("ValidPass123!"),
                "VOLUNTEER",
                false));

        mockMvc.perform(post("/login")
                        .with(csrf())
                        .param("username", "deactivated-user-correct-password")
                        .param("password", "ValidPass123!"))
                .andExpect(redirectedUrl("/index.html?deactivated"));
    }

    @Test
    void deactivatedAccountIsIdentifiedEvenWhenPasswordIsIncorrect() throws Exception {
        userRepository.save(new UserEntity(
                "deactivated-user-wrong-password",
                "Deactivated User",
                passwordEncoder.encode("ValidPass123!"),
                "VOLUNTEER",
                false));

        mockMvc.perform(post("/login")
                        .with(csrf())
                        .param("username", "deactivated-user-wrong-password")
                        .param("password", "WrongPass123!"))
                .andExpect(redirectedUrl("/index.html?deactivated"));
    }

    @Test
    void invalidCredentialsKeepGenericLoginMessageRedirect() throws Exception {
        mockMvc.perform(post("/login")
                        .with(csrf())
                        .param("username", "unknown-user")
                        .param("password", "InvalidPass123!"))
                .andExpect(redirectedUrl("/index.html?error"));
    }
}
