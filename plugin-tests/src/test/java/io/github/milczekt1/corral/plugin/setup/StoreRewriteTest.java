package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StoreRewriteTest {

    @TempDir
    Path root;

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static byte[] index(String before, String after, Set<String> seeded, Set<String> removed) {
        try {
            Method index = SetupProgram.type("StoreRewrite").getDeclaredMethod("index", byte[].class, byte[].class,
                    Set.class, Set.class);
            index.setAccessible(true);
            return (byte[]) index.invoke(null, bytes(before), bytes(after), seeded, removed);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object snapshot(Path dir) {
        try {
            Method of = SetupProgram.type("StoreSnapshot").getDeclaredMethod("of", Path.class);
            of.setAccessible(true);
            return of.invoke(null, dir);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object change(String id, String kind) {
        try {
            Class<?> type = SetupProgram.type("RuleChange");
            Constructor<?> constructor = type.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            Object chosen = null;
            for (Object constant : SetupProgram.type("ChangeKind").getEnumConstants()) {
                if (constant.toString().equals(kind)) {
                    chosen = constant;
                }
            }
            return constructor.newInstance(id, chosen, 0, 0);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void apply(Object before, Path dir, List<Object> changes) {
        try {
            Method apply = SetupProgram.type("StoreRewrite").getDeclaredMethod("apply",
                    SetupProgram.type("StoreSnapshot"), Path.class, List.class);
            apply.setAccessible(true);
            apply.invoke(null, before, dir, changes);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void restore(Object snapshot) {
        try {
            Method restore = SetupProgram.type("StoreRewrite").getDeclaredMethod("restore",
                    SetupProgram.type("StoreSnapshot"));
            restore.setAccessible(true);
            restore.invoke(null, snapshot);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private Path write(String name, String content) throws IOException {
        Path file = root.resolve(name);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void nothingSeededOrRemovedKeepsTheIndexByteForByte() {
        String stock = "#Fri Dec 18 10:00:00 CET 2026\nb=fileB\na\\ x=fileA\n";
        assertThat(text(index(stock, "a\\ x=fileA\nb=fileB\nc=fileC\n", Set.of(), Set.of()))).isEqualTo(stock);
    }

    @Test
    void aSeededKeyGoesInKeyOrderInASortedIndex() {
        String after = "a=fa\nb=fb\nc=fc\nd=fd\n";
        assertThat(text(index("a=fa\nc=fc\n", after, Set.of("b", "d"), Set.of()))).isEqualTo(after);
    }

    @Test
    void aSeededKeyIsAppendedToAnUnsortedIndex() {
        assertThat(text(index("#date\nc=fc\na=fa\n", "a=fa\nb=fb\nc=fc\n", Set.of("b"), Set.of())))
                .isEqualTo("#date\nc=fc\na=fa\nb=fb\n");
    }

    @Test
    void aRemovedKeyLosesItsLineAndItsFile() throws IOException {
        Path dir = Files.createDirectories(root.resolve("store"));
        Files.writeString(dir.resolve("stored.rules"), "a=fa\nold\\ rule=fo\n");
        Files.writeString(dir.resolve("fa"), "x\n");
        Files.writeString(dir.resolve("fo"), "y\n");
        Object before = snapshot(dir);
        Files.writeString(dir.resolve("fa"), "x2\n");
        apply(before, dir, List.of(change("a", "UNCHANGED"), change("old rule", "REMOVED")));
        assertThat(Files.readString(dir.resolve("stored.rules"))).isEqualTo("a=fa\n");
        assertThat(dir.resolve("fo")).doesNotExist();
        assertThat(Files.readString(dir.resolve("fa"))).isEqualTo("x\n");
    }

    @Test
    void anUnchangedRuleGetsItsOldBytesBackWithStaleLineNumbers() throws IOException {
        Path dir = Files.createDirectories(root.resolve("store"));
        Files.writeString(dir.resolve("stored.rules"), "r=fr\n");
        Files.writeString(dir.resolve("fr"), "A.m(A.java:10)\n");
        Object before = snapshot(dir);
        Files.writeString(dir.resolve("fr"), "A.m(A.java:14)\n");
        apply(before, dir, List.of(change("r", "UNCHANGED")));
        assertThat(Files.readString(dir.resolve("fr"))).isEqualTo("A.m(A.java:10)\n");
    }

    @Test
    void aRuleCleanBeforeAndAfterKeepsNoFile() throws IOException {
        Path dir = Files.createDirectories(root.resolve("store"));
        Files.writeString(dir.resolve("stored.rules"), "r=fr\n");
        Object before = snapshot(dir);
        apply(before, dir, List.of(change("r", "UNCHANGED")));
        assertThat(dir.resolve("fr")).doesNotExist();
        assertThat(Files.readString(dir.resolve("stored.rules"))).isEqualTo("r=fr\n");
    }

    @Test
    void restoreMakesTheDirectoryEqualToTheSnapshot() throws IOException {
        Path dir = Files.createDirectories(root.resolve("store"));
        Files.writeString(dir.resolve("stored.rules"), "a=fa\nb=fb\n");
        Files.writeString(dir.resolve("fa"), "1\n");
        Files.writeString(dir.resolve("fb"), "2\n");
        Object before = snapshot(dir);
        Files.writeString(dir.resolve("fa"), "changed\n");
        Files.delete(dir.resolve("fb"));
        Files.writeString(dir.resolve("fnew"), "new\n");
        restore(before);
        assertThat(Files.readString(dir.resolve("fa"))).isEqualTo("1\n");
        assertThat(Files.readString(dir.resolve("fb"))).isEqualTo("2\n");
        assertThat(dir.resolve("fnew")).doesNotExist();
        assertThat(Files.readString(dir.resolve("stored.rules"))).isEqualTo("a=fa\nb=fb\n");
    }

    @Test
    void restoreAllPutsBackEveryStoreBeforeNamingTheOneThatFailed() throws IOException {
        Path lost = Files.createDirectories(root.resolve("lost"));
        Files.writeString(lost.resolve("stored.rules"), "a=fa\n");
        Path kept = Files.createDirectories(root.resolve("kept"));
        Files.writeString(kept.resolve("stored.rules"), "b=fb\n");
        List<Object> snapshots = List.of(snapshot(lost), snapshot(kept));
        Files.delete(lost.resolve("stored.rules"));
        Files.delete(lost);
        Files.writeString(lost, "a file where the store was\n");
        Files.writeString(kept.resolve("stored.rules"), "b=re-frozen\n");

        assertThatThrownBy(() -> restoreAll(snapshots)).hasMessageStartingWith("cannot put back the freeze store "
                + lost + ": ");
        assertThat(Files.readString(kept.resolve("stored.rules"))).isEqualTo("b=fb\n");
    }

    private static void restoreAll(List<Object> snapshots) {
        try {
            Method restoreAll = SetupProgram.type("StoreRewrite").getDeclaredMethod("restoreAll", Collection.class);
            restoreAll.setAccessible(true);
            restoreAll.invoke(null, snapshots);
        } catch (InvocationTargetException e) {
            throw (RuntimeException) e.getCause();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aStoreNoModuleReadsIsReportedWhenTheRunChangedIt() throws IOException {
        Path reconciled = Files.createDirectories(root.resolve("reconciled"));
        Path untouched = Files.createDirectories(root.resolve("untouched"));
        Path written = Files.createDirectories(root.resolve("written"));
        for (Path dir : List.of(reconciled, untouched, written)) {
            Files.writeString(dir.resolve("stored.rules"), "a=fa\n");
            Files.writeString(dir.resolve("fa"), "A.m(A.java:10)\n");
        }
        List<Object> snapshots = List.of(snapshot(reconciled), snapshot(untouched), snapshot(written));
        Files.writeString(reconciled.resolve("fa"), "A.m(A.java:11)\n");
        Files.writeString(written.resolve("fa"), "A.m(A.java:11)\n");

        assertThat(changedOutside(snapshots, Set.of(reconciled))).containsExactly(written);
    }

    @SuppressWarnings("unchecked")
    private static List<Path> changedOutside(List<Object> snapshots, Set<Path> reconciled) {
        try {
            Method changedOutside = SetupProgram.type("Upgrade").getDeclaredMethod("changedOutside",
                    Collection.class, Set.class);
            changedOutside.setAccessible(true);
            return (List<Path>) changedOutside.invoke(null, snapshots, reconciled);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aCrlfIndexAndFileKeepTheirLineEndings() throws IOException {
        assertThat(text(index("a=fa\r\nc=fc\r\n", "a=fa\nb=fb\nc=fc\n", Set.of("b"), Set.of())))
                .isEqualTo("a=fa\r\nb=fb\r\nc=fc\r\n");
        Path dir = Files.createDirectories(root.resolve("store"));
        Files.writeString(dir.resolve("stored.rules"), "r=fr\r\n");
        Files.writeString(dir.resolve("fr"), "A.m(A.java:10)\r\nB.m(B.java:3)\r\n");
        Object before = snapshot(dir);
        Files.writeString(dir.resolve("fr"), "A.m(A.java:11)\nB.m(B.java:4)\n");
        apply(before, dir, List.of(change("r", "UNCHANGED")));
        assertThat(Files.readString(dir.resolve("fr"))).isEqualTo("A.m(A.java:10)\r\nB.m(B.java:3)\r\n");
    }

    @Test
    void aRemovedKeyDoesNotDeleteAFileAKeptKeyStillNames() throws IOException {
        Path dir = Files.createDirectories(root.resolve("store"));
        Files.writeString(dir.resolve("stored.rules"), "kept=shared\nold=shared\n");
        Files.writeString(dir.resolve("shared"), "A.m(A.java:10)\n");
        Object before = snapshot(dir);
        Files.writeString(dir.resolve("shared"), "A.m(A.java:12)\n");
        apply(before, dir, List.of(change("kept", "UNCHANGED"), change("old", "REMOVED")));
        assertThat(Files.readString(dir.resolve("shared"))).isEqualTo("A.m(A.java:10)\n");
        assertThat(Files.readString(dir.resolve("stored.rules"))).isEqualTo("kept=shared\n");
    }
}
