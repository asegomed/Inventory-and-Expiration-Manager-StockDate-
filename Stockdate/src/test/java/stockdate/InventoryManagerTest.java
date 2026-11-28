package stockdate;

import jakarta.validation.Validation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import stockdate.persistence.entity.BatchEntity;
import stockdate.persistence.entity.CategoryEntity;
import stockdate.persistence.entity.DiscardReason;
import stockdate.persistence.entity.MovementType;
import stockdate.persistence.entity.UserEntity;
import stockdate.persistence.repository.CategoryRepository;
import stockdate.persistence.repository.InventoryRepository;
import stockdate.persistence.repository.MovementRepository;
import stockdate.persistence.repository.UserRepository;
import stockdate.presentation.dto.request.CreateBatchRequest;
import stockdate.presentation.dto.request.DispatchRequest;
import stockdate.presentation.dto.request.DiscardRequest;
import stockdate.presentation.dto.response.BatchDTO.ExpirationStatus;
import stockdate.service.InventoryManager;
import stockdate.service.factory.Factory;
import stockdate.service.observer.Observer;
import stockdate.service.strategy.BestBeforeStrategy;
import stockdate.service.strategy.UseByStrategy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryManagerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);
    private static final String USERNAME = "volunteer";

    private InventoryRepository inventoryRepository;
    private CategoryRepository categoryRepository;
    private MovementRepository movementRepository;
    private UserRepository userRepository;
    private Observer observer;
    private CategoryEntity category;
    private UserEntity user;
    private InventoryManager manager;

    @BeforeEach
    void setUp() {
        inventoryRepository = mock(InventoryRepository.class);
        categoryRepository = mock(CategoryRepository.class);
        movementRepository = mock(MovementRepository.class);
        userRepository = mock(UserRepository.class);
        observer = mock(Observer.class);
        category = new CategoryEntity("Dry goods");
        user = new UserEntity(USERNAME, "Test Volunteer", "hash", "VOLUNTEER", true);
        Factory factory = new Factory(List.of(new UseByStrategy(), new BestBeforeStrategy()), 7, 14);
        manager = new InventoryManager(
                inventoryRepository,
                factory,
                List.of(observer),
                Validation.buildDefaultValidatorFactory().getValidator(),
                Clock.fixed(Instant.parse("2026-03-10T12:00:00Z"), ZoneOffset.UTC),
                categoryRepository,
                movementRepository,
                userRepository,
                () -> { });
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(category));
        when(userRepository.findByUsernameIgnoreCase(USERNAME)).thenReturn(Optional.of(user));
    }

    @Test
    void readsAndMapsInventorySearchCategoriesAndMovements() {
        BatchEntity batch = batch("Rice", 5, TODAY.plusDays(2), ExpirationDateType.USE_BY);
        when(inventoryRepository.findAllByActiveTrueOrderByExpirationDateAscIdAsc()).thenReturn(List.of(batch));
        when(inventoryRepository.searchActiveBatches(null, 1L, ExpirationStatus.RED.name(),
                TODAY.toString(), TODAY.plusDays(7).toString(), TODAY.plusDays(14).toString()))
                .thenReturn(List.of(batch));
        when(categoryRepository.findAll()).thenReturn(List.of(category));
        var movement = new stockdate.persistence.entity.StockMovementEntity(
                batch, user, MovementType.ENTRY, 5, null);
        when(movementRepository.findAllByOrderByCreatedAtDescIdDesc()).thenReturn(List.of(movement));

        assertEquals(1, manager.getBatches().size());
        assertEquals(1, manager.searchBatches(" ", 1L, ExpirationStatus.RED).size());
        assertEquals(1, manager.getCategories().size());
        var mappedMovement = manager.getMovements().get(0);
        assertEquals("Rice", mappedMovement.productName());
        assertEquals(USERNAME, mappedMovement.username());
    }

    @Test
    void createsNormalizedCategoryAndReusesExistingCategory() {
        when(categoryRepository.findByNameIgnoreCase("Canned food")).thenReturn(Optional.empty());
        when(categoryRepository.save(any(CategoryEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(categoryRepository.findByNameIgnoreCase("Dry goods")).thenReturn(Optional.of(category));

        assertEquals("Canned food", manager.createCategory("  Canned food ").name());
        assertEquals("Dry goods", manager.createCategory("Dry goods").name());
        verify(categoryRepository).save(any(CategoryEntity.class));
    }

    @Test
    void rejectsBlankOrOverlongCategoryNames() {
        assertThrows(IllegalArgumentException.class, () -> manager.createCategory("  "));
        assertThrows(IllegalArgumentException.class, () -> manager.createCategory("x".repeat(51)));
        verify(categoryRepository, never()).save(any(CategoryEntity.class));
    }

    @Test
    void registersBatchWithEntryMovementAndObserverNotification() {
        CreateBatchRequest request = request("  Rice ", 5, TODAY.plusDays(30),
                ExpirationDateType.USE_BY, false);
        when(inventoryRepository.saveAndFlush(any(BatchEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var result = manager.registerBatch(request, USERNAME);

        assertEquals("Rice", result.productName());
        assertEquals(5, result.quantity());
        verify(movementRepository).save(any(stockdate.persistence.entity.StockMovementEntity.class));
        verify(observer).onStockChanged();
    }

    @Test
    void notifiesObserversAfterTransactionCommit() {
        when(inventoryRepository.saveAndFlush(any(BatchEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        TransactionSynchronizationManager.initSynchronization();
        try {
            manager.registerBatch(request("Rice", 5, TODAY.plusDays(30),
                    ExpirationDateType.USE_BY, false), USERNAME);

            verify(observer, never()).onStockChanged();
            for (TransactionSynchronization synchronization
                    : TransactionSynchronizationManager.getSynchronizations()) {
                synchronization.afterCommit();
            }
            verify(observer).onStockChanged();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void rejectsInvalidBatchDataBeforeWriting() {
        assertThrows(IllegalArgumentException.class, () -> manager.registerBatch(null, USERNAME));
        assertThrows(IllegalArgumentException.class,
                () -> manager.registerBatch(request("Rice", 0, TODAY.plusDays(3),
                        ExpirationDateType.USE_BY, false), USERNAME));
        assertThrows(IllegalArgumentException.class,
                () -> manager.registerBatch(request("Rice", 5, TODAY.minusDays(1),
                        ExpirationDateType.USE_BY, false), USERNAME));
        assertThrows(IllegalArgumentException.class,
                () -> manager.registerBatch(request("Rice", 5, TODAY.minusDays(1),
                        ExpirationDateType.BEST_BEFORE, false), USERNAME));
        verify(inventoryRepository, never()).saveAndFlush(any(BatchEntity.class));
    }

    @Test
    void acceptsConfirmedPastBestBeforeDate() {
        when(inventoryRepository.saveAndFlush(any(BatchEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var result = manager.registerBatch(request("Rice", 5, TODAY.minusDays(1),
                ExpirationDateType.BEST_BEFORE, true), USERNAME);

        assertEquals(ExpirationStatus.EXPIRED, result.status());
    }

    @Test
    void updatesBatchAndRecordsQuantityAdjustment() {
        BatchEntity batch = batch("Rice", 5, TODAY.plusDays(20), ExpirationDateType.USE_BY);
        when(inventoryRepository.findById(null)).thenReturn(Optional.of(batch));
        when(inventoryRepository.save(batch)).thenReturn(batch);

        var result = manager.updateBatch(null, request("Rice", 8, TODAY.plusDays(20),
                ExpirationDateType.USE_BY, false), USERNAME);

        assertEquals(8, result.quantity());
        verify(movementRepository).save(any(stockdate.persistence.entity.StockMovementEntity.class));
    }

    @Test
    void zeroQuantityUpdateDeactivatesBatchAndRecordsAdjustment() {
        BatchEntity batch = batch("Rice", 5, TODAY.plusDays(20), ExpirationDateType.USE_BY);
        when(inventoryRepository.findById(null)).thenReturn(Optional.of(batch));
        when(inventoryRepository.save(batch)).thenReturn(batch);

        var result = manager.updateBatch(null, request("Rice", 0, TODAY.plusDays(20),
                ExpirationDateType.USE_BY, false), USERNAME);

        assertFalse(result.active());
        verify(movementRepository).save(any(stockdate.persistence.entity.StockMovementEntity.class));
    }

    @Test
    void rejectsMissingOrInactiveBatchUpdatesAndMissingCategory() {
        assertThrows(java.util.NoSuchElementException.class,
                () -> manager.updateBatch(UUID.randomUUID(), request("Rice", 3, TODAY.plusDays(20),
                        ExpirationDateType.USE_BY, false), USERNAME));
        BatchEntity inactive = batch("Rice", 5, TODAY.plusDays(20), ExpirationDateType.USE_BY);
        inactive.deactivate();
        when(inventoryRepository.findById(null)).thenReturn(Optional.of(inactive));
        assertThrows(IllegalArgumentException.class,
                () -> manager.updateBatch(null, request("Rice", 3, TODAY.plusDays(20),
                        ExpirationDateType.USE_BY, false), USERNAME));
        when(inventoryRepository.findById(null)).thenReturn(Optional.of(batch(
                "Rice", 5, TODAY.plusDays(20), ExpirationDateType.USE_BY)));
        when(categoryRepository.findById(2L)).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class,
                () -> manager.updateBatch(null, new CreateBatchRequest("Rice", 2L, 3, "Shelf",
                        TODAY.plusDays(20), ExpirationDateType.USE_BY, false), USERNAME));
    }

    @Test
    void dispatchesAvailableStockAndDeactivatesWhenEmpty() {
        BatchEntity batch = batch("Rice", 5, TODAY.plusDays(2), ExpirationDateType.USE_BY);
        setId(batch, UUID.randomUUID());
        when(inventoryRepository.findById(batch.getId())).thenReturn(Optional.of(batch));
        when(inventoryRepository.findAllByActiveTrueAndProductNameIgnoreCaseOrderByExpirationDateAscIdAsc("Rice"))
                .thenReturn(List.of(batch));
        when(inventoryRepository.save(batch)).thenReturn(batch);

        var result = manager.dispatch(batch.getId(), new DispatchRequest(5, null), USERNAME);

        assertFalse(result.active());
        assertEquals(0, result.quantity());
        verify(movementRepository).save(any(stockdate.persistence.entity.StockMovementEntity.class));
    }

    @Test
    void requiresOverrideReasonWhenDispatchSkipsEarlierBatch() {
        BatchEntity first = batch("Rice", 5, TODAY.plusDays(1), ExpirationDateType.USE_BY);
        BatchEntity selected = batch("Rice", 5, TODAY.plusDays(3), ExpirationDateType.USE_BY);
        setId(first, UUID.randomUUID());
        setId(selected, UUID.randomUUID());
        when(inventoryRepository.findById(selected.getId())).thenReturn(Optional.of(selected));
        when(inventoryRepository.findAllByActiveTrueAndProductNameIgnoreCaseOrderByExpirationDateAscIdAsc("Rice"))
                .thenReturn(List.of(first, selected));

        assertThrows(IllegalArgumentException.class,
                () -> manager.dispatch(selected.getId(), new DispatchRequest(1, " "), USERNAME));
        when(inventoryRepository.save(selected)).thenReturn(selected);
        assertEquals(4, manager.dispatch(selected.getId(),
                new DispatchRequest(1, "Urgent request"), USERNAME).quantity());
    }

    @Test
    void rejectsInvalidDispatchRequestsAndExpiredUseByBatches() {
        BatchEntity batch = batch("Rice", 5, TODAY.minusDays(1), ExpirationDateType.USE_BY);
        setId(batch, UUID.randomUUID());
        when(inventoryRepository.findById(batch.getId())).thenReturn(Optional.of(batch));
        assertThrows(IllegalArgumentException.class,
                () -> manager.dispatch(batch.getId(), null, USERNAME));
        assertThrows(IllegalArgumentException.class,
                () -> manager.dispatch(batch.getId(), new DispatchRequest(1, null), USERNAME));
        batch.update("Rice", category, 5, "Shelf", TODAY.plusDays(1), ExpirationDateType.USE_BY);
        assertThrows(IllegalArgumentException.class,
                () -> manager.dispatch(batch.getId(), new DispatchRequest(6, null), USERNAME));
        batch.update("Rice", category, 5, "Shelf", TODAY.minusDays(1), ExpirationDateType.USE_BY);
        assertThrows(IllegalArgumentException.class,
                () -> manager.dispatch(batch.getId(), new DispatchRequest(1, null), USERNAME));
    }

    @Test
    void rejectsInactiveAndMissingBatchesForStockOperations() {
        assertThrows(java.util.NoSuchElementException.class,
                () -> manager.dispatch(UUID.randomUUID(), new DispatchRequest(1, null), USERNAME));
        BatchEntity inactive = batch("Rice", 5, TODAY.plusDays(3), ExpirationDateType.USE_BY);
        inactive.deactivate();
        when(inventoryRepository.findById(null)).thenReturn(Optional.of(inactive));
        assertThrows(IllegalArgumentException.class,
                () -> manager.dispatch(null, new DispatchRequest(1, null), USERNAME));
        assertThrows(IllegalArgumentException.class,
                () -> manager.discard(new DiscardRequest(null, 1, DiscardReason.OTHER), USERNAME));
    }

    @Test
    void discardsStockAndDeactivatesWhenQuantityReachesZero() {
        BatchEntity batch = batch("Rice", 4, TODAY.plusDays(20), ExpirationDateType.USE_BY);
        setId(batch, UUID.randomUUID());
        when(inventoryRepository.findById(batch.getId())).thenReturn(Optional.of(batch));
        when(inventoryRepository.save(batch)).thenReturn(batch);

        var result = manager.discard(new DiscardRequest(batch.getId(), 4, DiscardReason.DAMAGED), USERNAME);

        assertEquals(0, result.quantity());
        assertFalse(result.active());
        verify(observer).onStockChanged();
    }

    @Test
    void validatesDiscardQuantityAndReasonAndBatchState() {
        assertThrows(IllegalArgumentException.class,
                () -> manager.discard(new DiscardRequest(UUID.randomUUID(), 0, DiscardReason.OTHER), USERNAME));
        BatchEntity batch = batch("Rice", 2, TODAY.plusDays(20), ExpirationDateType.USE_BY);
        setId(batch, UUID.randomUUID());
        when(inventoryRepository.findById(batch.getId())).thenReturn(Optional.of(batch));
        assertThrows(IllegalArgumentException.class,
                () -> manager.discard(new DiscardRequest(batch.getId(), 3, DiscardReason.OTHER), USERNAME));
    }

    @Test
    void deactivatesBatchAndRejectsRepeatedDeactivation() {
        BatchEntity batch = batch("Rice", 2, TODAY.plusDays(20), ExpirationDateType.USE_BY);
        setId(batch, UUID.randomUUID());
        when(inventoryRepository.findById(batch.getId())).thenReturn(Optional.of(batch));
        when(inventoryRepository.save(batch)).thenReturn(batch);

        manager.deleteBatch(batch.getId(), USERNAME);

        assertFalse(batch.isActive());
        verify(movementRepository).save(any(stockdate.persistence.entity.StockMovementEntity.class));
        assertThrows(IllegalArgumentException.class, () -> manager.deleteBatch(batch.getId(), USERNAME));
        assertThrows(java.util.NoSuchElementException.class,
                () -> manager.deleteBatch(UUID.randomUUID(), USERNAME));
    }

    private BatchEntity batch(String name, int quantity, LocalDate expirationDate,
                              ExpirationDateType dateType) {
        return new BatchEntity(name, category, quantity, "Shelf 1", expirationDate, dateType);
    }

    private CreateBatchRequest request(String name, int quantity, LocalDate expirationDate,
                                       ExpirationDateType dateType, boolean confirmed) {
        return new CreateBatchRequest(name, 1L, quantity, "Shelf 1", expirationDate, dateType, confirmed);
    }

    private void setId(BatchEntity batch, UUID id) {
        ReflectionTestUtils.setField(batch, "id", id);
    }
}
