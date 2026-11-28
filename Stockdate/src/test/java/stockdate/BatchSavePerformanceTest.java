package stockdate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("performance")
class BatchSavePerformanceTest extends NfrIntegrationTestSupport {

    private static final long TARGET_MILLIS = 1_000;

    @Test
    void batchRegistrationApiRespondsWithinOneSecondAfterWarmup() throws Exception {
        postBatch();
        for (int attempt = 0; attempt < 5; attempt++) {
            long start = System.nanoTime();
            postBatch();
            long elapsedMillis = (System.nanoTime() - start) / 1_000_000;
            assertTrue(elapsedMillis < TARGET_MILLIS,
                    () -> "Batch registration took " + elapsedMillis + " ms; target is under 1000 ms.");
        }
    }

    private void postBatch() throws Exception {
        String productName = "Performance " + UUID.randomUUID();
        String body = """
                {
                  "productName": "%s",
                  "categoryId": %d,
                  "quantity": 20,
                  "storageLocation": "Shelf P",
                  "expirationDate": "%s",
                  "expirationDateType": "USE_BY",
                  "pastBestBeforeConfirmed": false
                }
                """.formatted(productName, categoryId, LocalDate.now().plusDays(60));
        MockHttpServletRequestBuilder request = MockMvcRequestBuilders.post("/api/inventory")
                .with(user("nfr-volunteer").roles("VOLUNTEER"))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        mockMvc.perform(request).andExpect(status().isCreated());
    }
}
