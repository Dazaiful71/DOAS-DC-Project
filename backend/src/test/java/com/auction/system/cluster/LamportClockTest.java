package com.auction.system.cluster;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class LamportClockTest {
    @Test void tickIsMonotonic() {
        LamportClock c = new LamportClock();
        long a = c.tick(), b = c.tick();
        assertThat(b).isGreaterThan(a);
    }

    @Test void receiveTakesMaxPlusOne() {
        LamportClock c = new LamportClock();
        c.tick();
        assertThat(c.onReceive(100)).isEqualTo(101);
        assertThat(c.onReceive(5)).isEqualTo(102); // never goes backwards
    }

    @Test void concurrentTicksAreUnique() throws Exception {
        LamportClock c = new LamportClock();
        var seen = ConcurrentHashMap.<Long>newKeySet();
        try (var ex = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 8; i++) ex.submit(() -> { for (int j = 0; j < 5000; j++) seen.add(c.tick()); });
            ex.shutdown();
            assertThat(ex.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(seen).hasSize(40_000);
    }
}
