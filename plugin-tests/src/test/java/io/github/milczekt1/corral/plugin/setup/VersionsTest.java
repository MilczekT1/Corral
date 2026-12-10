package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;

class VersionsTest {

    private static boolean below(String version, String other) {
        try {
            Method below = SetupProgram.type("Versions").getDeclaredMethod("below", String.class, String.class);
            below.setAccessible(true);
            return (boolean) below.invoke(null, version, other);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void theSameSnapshotIsNotBelowItself() {
        assertThat(below("0.6.2-SNAPSHOT", "0.6.2-SNAPSHOT")).isFalse();
    }

    @Test
    void aSnapshotSortsBelowItsRelease() {
        assertThat(below("0.6.2-SNAPSHOT", "0.6.2")).isTrue();
        assertThat(below("1.5.0-SNAPSHOT", "1.5.0")).isTrue();
        assertThat(below("0.6.2", "0.6.2-SNAPSHOT")).isFalse();
    }

    @Test
    void anEarlierReleaseIsBelowTheNextSnapshot() {
        assertThat(below("0.6.1", "0.6.2-SNAPSHOT")).isTrue();
    }

    @Test
    void numericPartsCompareAsNumbers() {
        assertThat(below("1.10.0", "1.5.0")).isFalse();
        assertThat(below("1.5", "1.5.0")).isFalse();
        assertThat(below("1.4.9", "1.5")).isTrue();
    }
}
