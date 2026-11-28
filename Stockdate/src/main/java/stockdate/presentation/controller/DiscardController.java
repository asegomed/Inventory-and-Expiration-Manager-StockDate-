package stockdate.presentation.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import stockdate.presentation.dto.request.DiscardRequest;
import stockdate.presentation.dto.response.BatchDTO;
import stockdate.service.InventoryManager;

@RestController
@RequestMapping("/api/admin/discards")
public class DiscardController {

    private final InventoryManager inventoryManager;

    public DiscardController(InventoryManager inventoryManager) {
        this.inventoryManager = inventoryManager;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BatchDTO discard(@Valid @RequestBody DiscardRequest request, Authentication authentication) {
        return inventoryManager.discard(request, authentication.getName());
    }
}
