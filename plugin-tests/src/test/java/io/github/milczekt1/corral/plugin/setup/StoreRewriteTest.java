package io.github.milczekt1.corral.plugin.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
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
        return (byte[]) SetupProgram.call("StoreRewrite", "index",
                new Class<?>[] {byte[].class, byte[].class, Set.class, Set.class}, bytes(before), bytes(after), seeded,
                removed);
    }

    private static Object snapshot(Path dir) {
        return SetupProgram.call("StoreSnapshot", "of", new Class<?>[] {Path.class}, dir);
    }

    private static Object change(String id, String kind) {
        return SetupProgram.newRecord("RuleChange", id, SetupProgram.constant("ChangeKind", kind), 0, 0);
    }

    private static void apply(Object before, List<Object> changes) {
        SetupProgram.call("StoreRewrite", "apply", new Class<?>[] {SetupProgram.type("StoreSnapshot"), List.class},
                before, changes);
    }

    private static void restore(Object snapshot) {
        SetupProgram.call("StoreRewrite", "restore", new Class<?>[] {SetupProgram.type("StoreSnapshot")}, snapshot);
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
        apply(before, List.of(change("a", "UNCHANGED"), change("old rule", "REMOVED")));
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
        apply(before, List.of(change("r", "UNCHANGED")));
        assertThat(Files.readString(dir.resolve("fr"))).isEqualTo("A.m(A.java:10)\n");
    }

    @Test
    void aRuleCleanBeforeAndAfterKeepsNoFile() throws IOException {
        Path dir = Files.createDirectories(root.resolve("store"));
        Files.writeString(dir.resolve("stored.rules"), "r=fr\n");
        Object before = snapshot(dir);
        apply(before, List.of(change("r", "UNCHANGED")));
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
        SetupProgram.call("StoreRewrite", "restoreAll", new Class<?>[] {Collection.class}, snapshots);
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
        return (List<Path>) SetupProgram.call("Upgrade", "changedOutside", new Class<?>[] {Collection.class, Set.class},
                snapshots, reconciled);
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
        apply(before, List.of(change("r", "UNCHANGED")));
        assertThat(Files.readString(dir.resolve("fr"))).isEqualTo("A.m(A.java:10)\r\nB.m(B.java:3)\r\n");
    }

    @Test
    void aRemovedKeyDoesNotDeleteAFileAKeptKeyStillNames() throws IOException {
        Path dir = Files.createDirectories(root.resolve("store"));
        Files.writeString(dir.resolve("stored.rules"), "kept=shared\nold=shared\n");
        Files.writeString(dir.resolve("shared"), "A.m(A.java:10)\n");
        Object before = snapshot(dir);
        Files.writeString(dir.resolve("shared"), "A.m(A.java:12)\n");
        apply(before, List.of(change("kept", "UNCHANGED"), change("old", "REMOVED")));
        assertThat(Files.readString(dir.resolve("shared"))).isEqualTo("A.m(A.java:10)\n");
        assertThat(Files.readString(dir.resolve("stored.rules"))).isEqualTo("kept=shared\n");
    }
}
