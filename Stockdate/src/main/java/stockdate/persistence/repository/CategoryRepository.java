package stockdate.persistence.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import stockdate.persistence.entity.CategoryEntity;

import java.util.Optional;

public interface CategoryRepository extends JpaRepository<CategoryEntity, Long> {

    Optional<CategoryEntity> findByNameIgnoreCase(String name);
}
