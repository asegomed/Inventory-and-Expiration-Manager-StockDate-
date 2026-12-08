package stockdate;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableAsync;
import stockdate.config.LegacyDatabaseMigrator;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

@SpringBootApplication
@EnableAsync
public class StockdateApplication { // application entry point. Starts Spring Boot and its web server

    private static final String MIGRATION_BEAN = "legacyDatabaseMigration";

    public static void main(String[] args) {
        SpringApplication.run(StockdateApplication.class, args);
    }

    @Bean
    static BeanFactoryPostProcessor entityManagerFactoryDependsOnMigration() {
        return beanFactory -> {
            String entityManagerFactory = "entityManagerFactory";
            if (!beanFactory.containsBeanDefinition(entityManagerFactory)) {
                return;
            }
            BeanDefinition definition = beanFactory.getBeanDefinition(entityManagerFactory);
            Set<String> dependencies = new LinkedHashSet<>();
            String[] existingDependencies = definition.getDependsOn();
            if (existingDependencies != null) {
                dependencies.addAll(Arrays.asList(existingDependencies));
            }
            dependencies.add(MIGRATION_BEAN);
            definition.setDependsOn(dependencies.toArray(String[]::new));
        };
    }

    @Bean(MIGRATION_BEAN)
    static InitializingBean migrateLegacyDatabase(DataSource dataSource) {
        return () -> {
            try (Connection connection = dataSource.getConnection()) {
                LegacyDatabaseMigrator.migrate(connection);
            }
        };
    }
}
