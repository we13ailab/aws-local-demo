package dev.we13ailab.flashsale;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class AsyncExecutionTest {
    @Autowired
    @Qualifier("applicationTaskExecutor")
    AsyncTaskExecutor executor;

    @Test
    void applicationTaskExecutorUsesVirtualThreads() throws Exception {
        Future<Boolean> virtual = executor.submit(() -> Thread.currentThread().isVirtual());
        assertTrue(virtual.get(5, TimeUnit.SECONDS));
    }
}
