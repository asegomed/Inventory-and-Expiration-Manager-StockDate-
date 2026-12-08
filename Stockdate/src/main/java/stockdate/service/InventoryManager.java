package stockdate.service;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import stockdate.ExpirationDateType;
import stockdate.persistence.entity.BatchEntity;
import stockdate.persistence.entity.CategoryEntity;
import stockdate.persistence.entity.MovementType;
import stockdate.persistence.entity.StockMovementEntity;
import stockdate.persistence.entity.UserEntity;
import stockdate.persistence.repository.CategoryRepository;
import stockdate.persistence.repository.InventoryRepository;
import stockdate.persistence.repository.MovementRepository;
import stockdate.persistence.repository.UserRepository;
import stockdate.presentation.dto.request.CreateBatchRequest;
import stockdate.presentation.dto.request.DispatchRequest;
import stockdate.presentation.dto.request.DiscardRequest;
import stockdate.presentation.dto.response.BatchDTO;
import stockdate.presentation.dto.response.CategoryDTO;
import stockdate.presentation.dto.response.MovementDTO;
import stockdate.presentation.dto.response.BatchDTO.ExpirationStatus;
import stockdate.service.factory.Factory;
import stockdate.service.observer.Observer;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.stream.Collectors;

// Validates and manages inventory batches. Notifies observers when stock changes.
@Service
public class InventoryManager {

    private final InventoryRepository inventoryRepository;
    private final Factory factory;
    private final List<Observer> observers;
    private final Validator validator;
    private final Clock clock;
    private final CategoryRepository categoryRepository;
    private final MovementRepository movementRepository;
    private final UserRepository userRepository;
    private final BatchWriteCheckpoint batchWriteCheckpoint;

    public InventoryManager(InventoryRepository inventoryRepository, Factory factory, List<Observer> observers,
                            Validator validator, Clock clock, CategoryRepository categoryRepository,
                            MovementRepository movementRepository, UserRepository userRepository,
                            BatchWriteCheckpoint batchWriteCheckpoint) {
        this.inventoryRepository = inventoryRepository;
        this.factory = factory;
        this.observers = List.copyOf(observers);
        this.validator = validator;
        this.clock = clock;
        this.categoryRepository = categoryRepository;
        this.movementRepository = movementRepository;
        this.userRepository = userRepository;
        this.batchWriteCheckpoint = batchWriteCheckpoint;
    }

    public List<BatchDTO> getBatches() {
        LocalDate today = LocalDate.now(clock);
        return inventoryRepository.findAllByActiveTrueOrderByExpirationDateAscIdAsc().stream()
                .map(batch -> factory.createBatchDto(batch, today))
                .toList();
    }

    public List<BatchDTO> searchBatches(String keyword, Long categoryId, ExpirationStatus status) {
        LocalDate today = LocalDate.now(clock);
        String cleanedKeyword = keyword == null || keyword.isBlank() ? null : keyword.trim();
        return inventoryRepository.searchActiveBatches(
                        cleanedKeyword,
                        categoryId,
                        status == null ? null : status.name(),
                        today.toString(),
                        today.plusDays(factory.getRedDaysThreshold()).toString(),
                        today.plusDays(factory.getYellowDaysThreshold()).toString())
                .stream()
                .map(batch -> factory.createBatchDto(batch, today))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MovementDTO> getMovements() {
        return movementRepository.findAllByOrderByCreatedAtDescIdDesc().stream()
                .map(movement -> new MovementDTO(
                        movement.getId(),
                        movement.getBatch().getId(),
                        movement.getBatch().getProductName(),
                        movement.getType(),
                        movement.getQuantity(),
                        movement.getReason(),
                        movement.getUser().getUsername(),
                        movement.getUser().getFullName(),
                        movement.getCreatedAt()))
                .toList();
    }

    public List<CategoryDTO> getCategories() {
        return categoryRepository.findAll().stream()
                .map(category -> new CategoryDTO(category.getId(), category.getName()))
                .toList();
    }

    @Transactional
    public CategoryDTO createCategory(String name) {
        String normalizedName = name == null ? "" : name.trim();
        if (normalizedName.isEmpty() || normalizedName.length() > 50) {
            throw new IllegalArgumentException("Category name must contain 1 to 50 characters.");
        }
        CategoryEntity category = categoryRepository.findByNameIgnoreCase(normalizedName)
                .orElseGet(() -> categoryRepository.save(new CategoryEntity(normalizedName)));
        return new CategoryDTO(category.getId(), category.getName());
    }

    private CategoryEntity findCategory(Long id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Category not found."));
    }

    @Transactional
    public BatchDTO registerBatch(CreateBatchRequest request, String username) {
        LocalDate today = LocalDate.now(clock);
        validateBatch(request, today);
        if (request.quantity() <= 0) {
            throw new IllegalArgumentException("Quantity must be greater than zero for a new batch.");
        }

        CategoryEntity category = findCategory(request.categoryId());
        BatchEntity saved = inventoryRepository.saveAndFlush(factory.createBatch(request, category));
        batchWriteCheckpoint.afterBatchSaved();
        movementRepository.save(new StockMovementEntity(saved, findUser(username), MovementType.ENTRY,
                saved.getQuantity(), null));
        notifyObservers();
        return factory.createBatchDto(saved, today);
    }

    @Transactional
    public BatchDTO updateBatch(UUID id, CreateBatchRequest request, String username) {
        LocalDate today = LocalDate.now(clock);
        validateBatch(request, today);

        BatchEntity batch = inventoryRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Batch not found."));
        if (!batch.isActive()) {
            throw new IllegalArgumentException("Inactive batches cannot be edited.");
        }
        int previousQuantity = batch.getQuantity();
        CreateBatchRequest data = request.trimmed();
        batch.update(data.productName(), findCategory(data.categoryId()), data.quantity(),
                data.storageLocation(), data.expirationDate(), data.expirationDateType());
        if (data.quantity() == 0) {
            batch.deactivate();
        }
        BatchEntity saved = inventoryRepository.save(batch);
        if (previousQuantity != data.quantity() || !saved.isActive()) {
            int changedUnits = Math.abs(previousQuantity - data.quantity());
            String reason = data.quantity() == 0
                    ? "Batch reached zero stock"
                    : data.quantity() > previousQuantity
                            ? "Inventory adjustment: quantity increased"
                            : "Inventory adjustment: quantity decreased";
            movementRepository.save(new StockMovementEntity(saved, findUser(username),
                    MovementType.ADJUSTMENT, changedUnits, reason));
        }
        notifyObservers();
        return factory.createBatchDto(saved, today);
    }

    @Transactional
    public BatchDTO dispatch(UUID id, DispatchRequest request, String username) {
        BatchEntity batch = findActiveBatch(id);
        int quantity = requirePositiveQuantity(request == null ? null : request.quantity(),
                "Dispatch quantity must be greater than zero.");
        LocalDate today = LocalDate.now(clock);
        if (!isDispatchable(batch, today)) {
            throw new IllegalArgumentException("Expired use-by batches cannot be dispatched.");
        }
        requireAvailableStock(batch, quantity);
        String overrideReason = checkFefoOrder(batch, request.overrideReason(), today);

        BatchEntity saved = decreaseStock(batch, quantity);
        movementRepository.save(new StockMovementEntity(saved, findUser(username), MovementType.DISPATCH,
                quantity, overrideReason));
        notifyObservers();
        return factory.createBatchDto(saved, today);
    }

    @Transactional
    public BatchDTO discard(DiscardRequest request, String username) {
        String invalidRequest = "A batch, positive quantity and discard reason are required.";
        if (request == null || request.batchId() == null || request.reason() == null) {
            throw new IllegalArgumentException(invalidRequest);
        }
        int quantity = requirePositiveQuantity(request.quantity(), invalidRequest);
        BatchEntity batch = findActiveBatch(request.batchId());
        requireAvailableStock(batch, quantity);

        BatchEntity saved = decreaseStock(batch, quantity);
        movementRepository.save(new StockMovementEntity(saved, findUser(username), MovementType.DISCARD,
                quantity, request.reason().name()));
        notifyObservers();
        return factory.createBatchDto(saved, LocalDate.now(clock));
    }

    private static int requirePositiveQuantity(Integer quantity, String message) {
        if (quantity == null || quantity <= 0) {
            throw new IllegalArgumentException(message);
        }
        return quantity;
    }

    private static void requireAvailableStock(BatchEntity batch, int quantity) {
        if (quantity > batch.getQuantity()) {
            throw new IllegalArgumentException("Quantity exceeds available stock. Maximum: " + batch.getQuantity());
        }
    }

    private boolean isDispatchable(BatchEntity batch, LocalDate today) {
        return factory.createStrategy(batch.getExpirationDateType())
                .canBeDispatched(batch.getExpirationDate(), today);
    }

    // FEFO rule (UC-04): skipping the earliest dispatchable batch of the same product needs a reason.
    private String checkFefoOrder(BatchEntity batch, String requestedReason, LocalDate today) {
        BatchEntity firstByFefo = inventoryRepository
                .findAllByActiveTrueAndProductNameIgnoreCaseOrderByExpirationDateAscIdAsc(batch.getProductName())
                .stream()
                .filter(candidate -> candidate.getQuantity() > 0)
                .filter(candidate -> isDispatchable(candidate, today))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No dispatchable stock is available."));
        String reason = requestedReason == null ? "" : requestedReason.trim();
        if (!batch.getId().equals(firstByFefo.getId()) && reason.isBlank()) {
            throw new IllegalArgumentException("An override reason is required when skipping the earliest batch.");
        }
        return reason.isBlank() ? null : reason;
    }

    // Shared by dispatch and discard: subtract units, deactivate at zero and save.
    private BatchEntity decreaseStock(BatchEntity batch, int quantity) {
        int remaining = batch.getQuantity() - quantity;
        batch.update(batch.getProductName(), batch.getCategory(), remaining,
                batch.getStorageLocation(), batch.getExpirationDate(), batch.getExpirationDateType());
        if (remaining == 0) {
            batch.deactivate();
        }
        return inventoryRepository.save(batch);
    }

    @Transactional
    public void deleteBatch(UUID id, String username) {
        BatchEntity batch = inventoryRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Batch not found."));
        if (!batch.isActive()) {
            throw new IllegalArgumentException("Batch is already inactive.");
        }
        batch.deactivate();
        inventoryRepository.save(batch);
        movementRepository.save(new StockMovementEntity(batch, findUser(username),
                MovementType.ADJUSTMENT, batch.getQuantity(), "Batch marked inactive"));
        notifyObservers();
    }

    private UserEntity findUser(String username) {
        return userRepository.findByUsernameIgnoreCase(username)
                .orElseThrow(() -> new NoSuchElementException("User not found."));
    }

    private BatchEntity findActiveBatch(UUID id) {
        BatchEntity batch = inventoryRepository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Batch not found."));
        if (!batch.isActive()) {
            throw new IllegalArgumentException("Batch is inactive.");
        }
        return batch;
    }

    private void notifyObservers() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    notifyObserversNow();
                }
            });
        } else {
            notifyObserversNow();
        }
    }

    private void notifyObserversNow() {
        for (Observer observer : observers) {
            observer.onStockChanged();
        }
    }

    private void validateBatch(CreateBatchRequest request, LocalDate today) {
        if (request == null) {
            throw new IllegalArgumentException("Batch data is required.");
        }
        String errors = validator.validate(request).stream()
                .map(ConstraintViolation::getMessage)
                .distinct()
                .sorted()
                .collect(Collectors.joining(" "));
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(errors);
        }
        if (request.quantity() < 0) {
            throw new IllegalArgumentException("Quantity cannot be negative.");
        }
        if (request.expirationDateType() == ExpirationDateType.BEST_BEFORE
                && request.expirationDate().isBefore(today) && !request.pastBestBeforeConfirmed()) {
            throw new IllegalArgumentException(
                    "Confirm that the food is still in good condition before using a past best-before date.");
        }
        factory.createStrategy(request.expirationDateType())
                .validateExpirationDate(request.expirationDate(), today);
    }
}
