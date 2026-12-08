package stockdate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import stockdate.presentation.controller.ApiExceptionHandler;
import stockdate.presentation.controller.InventoryController;
import stockdate.presentation.dto.request.DispatchRequest;
import stockdate.service.ExpirationAlertService;
import stockdate.service.InventoryManager;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// TC-24: a database failure must reach the user as HTTP 503 with a clear message, never as an empty result.
class DatabaseErrorHandlingTest {

    private InventoryManager inventoryManager;
    private ExpirationAlertService expirationAlertService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        inventoryManager = mock(InventoryManager.class);
        expirationAlertService = mock(ExpirationAlertService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new InventoryController(inventoryManager, expirationAlertService))
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void dashboardReturnsServiceUnavailableWhenDatabaseFails() throws Exception {
        when(expirationAlertService.getDashboard())
                .thenThrow(new DataAccessResourceFailureException("database is locked"));

        mockMvc.perform(get("/api/dashboard"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value(containsString("Nothing was saved")));
    }

    @Test
    void dispatchReturnsServiceUnavailableWhenDatabaseFails() throws Exception {
        UUID batchId = UUID.randomUUID();
        when(inventoryManager.dispatch(eq(batchId), any(DispatchRequest.class), anyString()))
                .thenThrow(new DataAccessResourceFailureException("disk I/O error"));

        mockMvc.perform(post("/api/inventory/" + batchId + "/dispatch")
                        .principal(new UsernamePasswordAuthenticationToken("volunteer", "n/a"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\": 2}"))
                .andExpect(status().isServiceUnavailable());
    }
}
