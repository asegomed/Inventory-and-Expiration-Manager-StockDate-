package stockdate;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import stockdate.persistence.entity.UserEntity;
import stockdate.persistence.repository.UserRepository;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:sqlite::memory:",
        "stockdate.browser.open=false"
})
@AutoConfigureMockMvc
class NfrIntegrationTestSupport {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    protected long categoryId;

    @BeforeEach
    void prepareVolunteerAndCategory() {
        jdbcTemplate.update("INSERT OR IGNORE INTO category(name) VALUES (?)", "Dry goods");
        categoryId = jdbcTemplate.queryForObject(
                "SELECT id FROM category WHERE name = ?", Long.class, "Dry goods");
        userRepository.findByUsernameIgnoreCase("nfr-volunteer")
                .orElseGet(() -> userRepository.save(new UserEntity(
                        "nfr-volunteer",
                        "NFR Volunteer",
                        passwordEncoder.encode("VolunteerPass123!"),
                        "VOLUNTEER",
                        true)));
    }
}
