package stockdate.presentation.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import stockdate.presentation.dto.request.CreateBatchRequest;
import stockdate.presentation.dto.request.CreateCategoryRequest;
import stockdate.presentation.dto.request.DispatchRequest;
import stockdate.presentation.dto.response.BatchDTO;
import stockdate.presentation.dto.response.DashboardDTO;
import stockdate.presentation.dto.response.MovementDTO;
import stockdate.presentation.dto.response.BatchDTO.ExpirationStatus;
import stockdate.presentation.dto.response.CategoryDTO;
import stockdate.service.ExpirationAlertService;
import stockdate.service.InventoryManager;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class InventoryController {

    private final InventoryManager inventoryManager;
    private final ExpirationAlertService expirationAlertService;

    public InventoryController(InventoryManager inventoryManager, ExpirationAlertService expirationAlertService) {
        this.inventoryManager = inventoryManager;
        this.expirationAlertService = expirationAlertService;
    }

    @GetMapping("/categories")
    public List<CategoryDTO> getCategories() {
        return inventoryManager.getCategories();
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public CategoryDTO createCategory(@Valid @RequestBody CreateCategoryRequest request) {
        return inventoryManager.createCategory(request.name());
    }

    @GetMapping("/inventory")
    public List<BatchDTO> getBatches(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) ExpirationStatus status) {
        return inventoryManager.searchBatches(q, categoryId, status);
    }

    @GetMapping("/movements")
    public List<MovementDTO> getMovements() {
        return inventoryManager.getMovements();
    }

    @PostMapping("/inventory")
    @ResponseStatus(HttpStatus.CREATED)
    public BatchDTO registerBatch(@Valid @RequestBody CreateBatchRequest request, Authentication authentication) {
        return inventoryManager.registerBatch(request, authentication.getName());
    }

    @PostMapping("/inventory/{id}/dispatch")
    public BatchDTO dispatch(@PathVariable UUID id, @Valid @RequestBody DispatchRequest request,
                             Authentication authentication) {
        return inventoryManager.dispatch(id, request, authentication.getName());
    }

    @PutMapping("/inventory/{id}")
    public BatchDTO updateBatch(@PathVariable UUID id, @Valid @RequestBody CreateBatchRequest request,
                                Authentication authentication) {
        return inventoryManager.updateBatch(id, request, authentication.getName());
    }

    @DeleteMapping("/inventory/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteBatch(@PathVariable UUID id, Authentication authentication) {
        inventoryManager.deleteBatch(id, authentication.getName());
    }

    @GetMapping("/dashboard")
    public DashboardDTO getDashboard() {
        return expirationAlertService.getDashboard();
    }
}
