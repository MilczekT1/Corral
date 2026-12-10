package com.acme.jobs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class WorkerTest {

    @Test
    void runsTheJob() throws InterruptedException {
        AtomicBoolean ran = new AtomicBoolean();
        new Worker().start(() -> ran.set(true)).join();

        assertTrue(ran.get());
    }
}
