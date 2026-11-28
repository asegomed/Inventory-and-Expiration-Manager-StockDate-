package stockdate.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import stockdate.persistence.entity.StockMovementEntity;

import java.util.List;

public interface MovementRepository extends JpaRepository<StockMovementEntity, Long> {

    List<StockMovementEntity> findAllByOrderByCreatedAtDescIdDesc();

    List<StockMovementEntity> findAllByCreatedAtGreaterThanEqualAndCreatedAtLessThan(
            String startInclusive, String endExclusive);
}
