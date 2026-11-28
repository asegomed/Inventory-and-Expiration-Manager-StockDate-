package stockdate.persistence.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import stockdate.persistence.entity.BatchEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface InventoryRepository extends JpaRepository<BatchEntity, UUID> {

    @Query(value = """
            SELECT b.*
            FROM batch b
            JOIN category c ON c.id = b.category_id
            WHERE b.active = 1
              AND (:keyword IS NULL
                   OR lower(b.product_name) LIKE '%' || lower(:keyword) || '%'
                   OR lower(c.name) LIKE '%' || lower(:keyword) || '%'
                   OR lower(b.storage_location) LIKE '%' || lower(:keyword) || '%')
              AND (:categoryId IS NULL OR b.category_id = :categoryId)
              AND (:status IS NULL
                   OR (:status = 'EXPIRED' AND b.expiration_date < :today)
                   OR (:status = 'RED' AND b.expiration_date >= :today
                       AND b.expiration_date <= :redDate)
                   OR (:status = 'YELLOW' AND b.expiration_date > :redDate
                       AND b.expiration_date <= :yellowDate)
                   OR (:status = 'GREEN' AND b.expiration_date > :yellowDate))
            ORDER BY b.expiration_date ASC, b.id ASC
            """, nativeQuery = true)
    List<BatchEntity> searchActiveBatches(
            @Param("keyword") String keyword,
            @Param("categoryId") Long categoryId,
            @Param("status") String status,
            @Param("today") String today,
            @Param("redDate") String redDate,
            @Param("yellowDate") String yellowDate);

    List<BatchEntity> findAllByActiveTrueOrderByExpirationDateAscIdAsc();

    List<BatchEntity> findAllByActiveTrueAndProductNameIgnoreCaseOrderByExpirationDateAscIdAsc(
            String productName);
}
