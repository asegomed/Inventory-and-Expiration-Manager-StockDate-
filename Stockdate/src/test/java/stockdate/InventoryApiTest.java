package stockdate;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import stockdate.presentation.dto.request.DispatchRequest;
import stockdate.service.InventoryManager;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Integration tests for test cases TC-01, TC-05, TC-11, TC-14, TC-19 and TC-25 (section 5.2).
class InventoryApiTest extends NfrIntegrationTestSupport {

    private static final String VOLUNTEER = "nfr-volunteer";
    // Every batch created here starts with this prefix so it can be removed after each test.
    // The integration tests share one in-memory database, so leftovers would change other tests' results.
    private static final String PREFIX = "ApiTest ";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private InventoryManager inventoryManager;

    @AfterEach
    void removeBatchesCreatedByThisTest() {
        jdbcTemplate.update("""
                DELETE FROM stock_movement
                WHERE batch_id IN (SELECT id FROM batch WHERE product_name LIKE 'ApiTest %')
                """);
        jdbcTemplate.update("DELETE FROM batch WHERE product_name LIKE 'ApiTest %'");
    }

    @Test
    void volunteerWithValidPasswordLandsOnMainView() throws Exception {
        mockMvc.perform(post("/login")
                        .with(csrf())
                        .param("username", VOLUNTEER)
                        .param("password", "VolunteerPass123!"))
                .andExpect(redirectedUrl("/main.html"));
    }

    @Test
    void validBatchIsSavedWithItsEntryMovement() throws Exception {
        String product = PREFIX + "Rice " + UUID.randomUUID();

        String response = mockMvc.perform(post("/api/inventory")
                        .with(user(VOLUNTEER).roles("VOLUNTEER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchJson(product, categoryId, 20, LocalDate.now().plusDays(30))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("GREEN"))
                .andExpect(jsonPath("$.quantity").value(20))
                .andReturn().getResponse().getContentAsString();

        String batchId = JsonPath.read(response, "$.id");
        assertEquals(1, queryInt("SELECT count(*) FROM stock_movement WHERE batch_id = ? AND type = 'ENTRY'",
                batchId));
    }

    @Test
    void batchWithUnknownCategoryIsRejectedAndNotSaved() throws Exception {
        String product = PREFIX + "Ghost " + UUID.randomUUID();

        mockMvc.perform(post("/api/inventory")
                        .with(user(VOLUNTEER).roles("VOLUNTEER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchJson(product, 999_999L, 5, LocalDate.now().plusDays(30))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Category not found."));

        assertEquals(0, queryInt("SELECT count(*) FROM batch WHERE product_name = ?", product));
    }

    @Test
    void searchWithNoMatchesReturnsAnEmptyList() throws Exception {
        mockMvc.perform(get("/api/inventory")
                        .param("q", "zzzz-no-product-has-this-name")
                        .with(user(VOLUNTEER).roles("VOLUNTEER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void dispatchOfABatchThatDoesNotExistReturns404() throws Exception {
        mockMvc.perform(post("/api/inventory/{id}/dispatch", UUID.randomUUID())
                        .with(user(VOLUNTEER).roles("VOLUNTEER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\": 1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Batch not found."));
    }

    // Threads are needed here to send both requests at the same moment. The executor is shut down in the
    // finally block; ExecutorService.close() only exists from Java 19 and the project targets Java 17.
    @SuppressWarnings({"PMD.DoNotUseThreads", "PMD.CloseResource"})
    @Test
    void twoSimultaneousDispatchesOfTheLastUnitsNeverLeaveNegativeStock() throws Exception {
        String product = PREFIX + "Beans " + UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO batch(id, product_name, category_id, quantity, storage_location,
                                  expiration_date, expiration_date_type, active)
                VALUES (?, ?, ?, 5, 'Shelf B', ?, 'USE_BY', 1)
                """, batchId.toString(), product, categoryId, LocalDate.now().plusDays(30).toString());

        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> dispatchAll = () -> {
            start.await();
            try {
                inventoryManager.dispatch(batchId, new DispatchRequest(5, null), VOLUNTEER);
                return true;
            } catch (IllegalArgumentException expected) {
                return false;
            }
        };
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<Boolean>> results = new ArrayList<>();
        try {
            results.add(executor.submit(dispatchAll));
            results.add(executor.submit(dispatchAll));
            start.countDown();
        } finally {
            executor.shutdown();
        }
        assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS));

        assertEquals(1, successes(results));
        assertEquals(0, queryInt("SELECT quantity FROM batch WHERE id = ?", batchId.toString()));
        assertEquals(1, queryInt("SELECT count(*) FROM stock_movement WHERE batch_id = ? AND type = 'DISPATCH'",
                batchId.toString()));
    }

    private static int successes(List<Future<Boolean>> results) throws InterruptedException, ExecutionException {
        int successes = 0;
        for (Future<Boolean> result : results) {
            if (result.get()) {
                successes++;
            }
        }
        return successes;
    }

    private int queryInt(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private static String batchJson(String product, long category, int quantity, LocalDate expirationDate) {
        return """
                {"productName": "%s", "categoryId": %d, "quantity": %d, "storageLocation": "Shelf A",
                 "expirationDate": "%s", "expirationDateType": "USE_BY", "pastBestBeforeConfirmed": false}
                """.formatted(product, category, quantity, expirationDate);
    }
}
