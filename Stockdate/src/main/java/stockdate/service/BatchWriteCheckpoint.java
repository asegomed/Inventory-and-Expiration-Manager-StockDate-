package stockdate.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

@FunctionalInterface
public interface BatchWriteCheckpoint {

    void afterBatchSaved();

    @Component
    @Profile("!fault-injection")
    class NoOp implements BatchWriteCheckpoint {

        @Override
        public void afterBatchSaved() {
            // The default profile intentionally has no fault-injection behavior.
        }
    }

    @Component
    @Profile("fault-injection")
    @SuppressWarnings("PMD.DoNotUseThreads")
    class FaultInjection implements BatchWriteCheckpoint {

        private final Path marker;

        public FaultInjection(@Value("${stockdate.fault-injection.marker}") Path marker) {
            this.marker = marker;
        }

        @Override
        public void afterBatchSaved() {
            try {
                Files.writeString(marker, "batch saved; movement not yet written");
                new CountDownLatch(1).await();
            } catch (IOException exception) {
                throw new IllegalStateException("Could not write the fault-injection marker.", exception);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Fault-injection checkpoint was interrupted.", exception);
            }
        }
    }
}
