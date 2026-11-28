package stockdate;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class AdminRouteSecurityTest extends NfrIntegrationTestSupport {

    @Test
    void volunteerCanUseDashboardInventoryDispatchAndHistory() throws Exception {
        var volunteer = user("nfr-volunteer").roles("VOLUNTEER");
        mockMvc.perform(get("/api/auth/me").with(volunteer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("VOLUNTEER"));
        mockMvc.perform(get("/main.html").with(volunteer))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/products.html")))
                .andExpect(content().string(containsString("/dispatch.html")))
                .andExpect(content().string(containsString("/movements.html")))
                .andExpect(content().string(containsString("data-admin-link hidden")));
        mockMvc.perform(get("/products.html").with(volunteer)).andExpect(status().isOk());
        mockMvc.perform(get("/dispatch.html").with(volunteer)).andExpect(status().isOk());
        mockMvc.perform(get("/movements.html").with(volunteer)).andExpect(status().isOk());
        mockMvc.perform(get("/api/dashboard").with(volunteer)).andExpect(status().isOk());
        mockMvc.perform(get("/api/inventory").with(volunteer)).andExpect(status().isOk());
        mockMvc.perform(get("/api/categories").with(volunteer)).andExpect(status().isOk());
        mockMvc.perform(get("/api/movements").with(volunteer)).andExpect(status().isOk());
    }

    @Test
    void volunteerIsRejectedFromEveryAdminApiAndPage() throws Exception {
        assertForbidden(get("/api/admin/users"));
        assertForbidden(get("/api/admin/reports/monthly").param("month", "2026-11"));
        assertForbidden(get("/api/admin/reports/monthly.csv").param("month", "2026-11"));
        assertForbidden(get("/admin/users.html"));
        assertForbidden(get("/admin/discards.html"));
        assertForbidden(get("/admin/reports.html"));
        assertForbidden(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/admin/discards")
                .with(csrf())
                .contentType("application/json")
                .content("{}"));
        assertForbidden(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/admin/users")
                .with(csrf())
                .contentType("application/json")
                .content("{}"));
        assertForbidden(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/admin/users/1")
                .with(csrf())
                .contentType("application/json")
                .content("{}"));
    }

    private void assertForbidden(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request.with(user("nfr-volunteer").roles("VOLUNTEER")))
                .andExpect(status().isForbidden());
    }
}
