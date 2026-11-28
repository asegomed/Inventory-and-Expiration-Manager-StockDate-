package stockdate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InventoryFilterAndCategoryTest extends NfrIntegrationTestSupport {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long otherCategoryId;

    @BeforeEach
    void addBatchesForEachExpirationStatus() {
        jdbcTemplate.update("""
                DELETE FROM batch
                WHERE product_name IN ('Expired batch', 'Soon batch', 'Upcoming batch', 'In-date batch')
                """);
        jdbcTemplate.update("INSERT OR IGNORE INTO category(name) VALUES (?)", "Canned goods");
        otherCategoryId = jdbcTemplate.queryForObject(
                "SELECT id FROM category WHERE name = ?", Long.class, "Canned goods");
        LocalDate today = LocalDate.now();
        insertBatch(categoryId, "Expired batch", today.minusDays(1));
        insertBatch(otherCategoryId, "Soon batch", today.plusDays(3));
        insertBatch(categoryId, "Upcoming batch", today.plusDays(10));
        insertBatch(categoryId, "In-date batch", today.plusDays(20));
    }

    @Test
    void statusAndCategoryFiltersReturnMatchingBatches() throws Exception {
        assertStatus("EXPIRED", "Expired");
        assertStatus("RED", "Soon");
        assertStatus("YELLOW", "Upcoming");
        assertStatus("GREEN", "In-date");

        mockMvc.perform(get("/api/inventory")
                        .param("categoryId", Long.toString(otherCategoryId))
                        .with(user("nfr-volunteer").roles("VOLUNTEER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].productName").value("Soon batch"));
    }

    @Test
    void authenticatedUserCanCreateCategory() throws Exception {
        mockMvc.perform(post("/api/categories")
                        .with(user("nfr-volunteer").roles("VOLUNTEER"))
                        .with(csrf())
                        .contentType("application/json")
                        .content("{\"name\":\"  Baking supplies  \"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Baking supplies"));
    }

    private void assertStatus(String filter, String productName) throws Exception {
        mockMvc.perform(get("/api/inventory")
                        .param("status", filter)
                        .with(user("nfr-volunteer").roles("VOLUNTEER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].productName").value(productName + " batch"));
    }

    private void insertBatch(long batchCategoryId, String name, LocalDate expirationDate) {
        jdbcTemplate.update("""
                INSERT INTO batch(id, product_name, category_id, quantity, storage_location,
                                  expiration_date, expiration_date_type, active)
                VALUES (?, ?, ?, 5, 'Test shelf', ?, 'USE_BY', 1)
                """, UUID.randomUUID().toString(), name, batchCategoryId, expirationDate.toString());
    }
}
