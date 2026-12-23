package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class VersionsTest {

    private static final String VERSION = System.getProperty("corral.version");

    private static Optional<String> mismatch(String corralVersion) {
        try {
            Method mismatch = SetupProgram.type("Versions").getDeclaredMethod("mismatch", String.class);
            mismatch.setAccessible(true);
            return ((Optional<?>) mismatch.invoke(null, corralVersion)).map(Object::toString);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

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

    @Test
    void theCorralThisPluginShipsWithMatches() {
        assertThat(mismatch(VERSION)).isEmpty();
    }

    @Test
    void anOlderCorralNeedsAnUpgrade() {
        assertThat(mismatch("0.6.1")).contains("Corral 0.6.1 is older than this plugin's " + VERSION + "; upgrade first");
    }

    @Test
    void aNewerCorralNeedsAPluginUpdate() {
        assertThat(mismatch("99.0.0")).contains("Corral 99.0.0 is newer than this plugin's " + VERSION
                + "; update the plugin: claude plugin marketplace update corral, then "
                + "claude plugin update corral@corral, then /reload-plugins");
    }
}
