package io.github.milczekt1.corral.format;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AntiFixPolicyTest {

    @Test
    void baselineCoversEveryDocumentedCheat() {
        String all = String.join("\n", AntiFixPolicy.clauses()).toLowerCase();

        assertTrue(all.contains("freeze store"), "must forbid editing the freeze store");
        assertTrue(all.contains("@suppresswarnings"), "must forbid suppressing");
        assertTrue(all.contains("@archignore"), "must forbid @ArchIgnore");
        assertTrue(all.contains("rename"), "must forbid renaming to dodge name-based rules");
        assertTrue(all.contains("@analyzeclasses"), "must forbid narrowing the scan");
        assertTrue(all.contains("locations"), "must forbid narrowing the scan's locations");
        assertTrue(all.contains("same rules"),
                "narrowing is legitimate only when another test runs the same rules on that code");
        assertTrue(all.contains("importoption"), "must forbid hiding code with ImportOptions");
        assertTrue(all.contains("weaken"), "must forbid weakening the rule");
        assertTrue(all.contains("corral.generated-sources") && all.contains("target/"),
                "must forbid passing maintained code off as generated");
        assertTrue(all.contains("debug info"),
                "must name the one dodge SourceScope does not catch: a class recording no source file");
        assertFalse(all.contains("dot-directory") || all.contains("build file beside"),
                "a source Corral cannot find is checked, so those are no longer dodges");
    }

    /** The escape hatches a reader can only reach by exact name: a file name and two property keys. */
    @Test
    void namesEveryEscapeHatchVerbatim() {
        String all = String.join("\n", AntiFixPolicy.clauses());

        assertTrue(all.contains("freeze.store.default.path"), "must name the store by the key that locates it");
        assertTrue(all.contains("archunit_ignore_patterns.txt"), "must forbid the ignore-patterns file");
        assertTrue(all.contains("archunit.freeze.refreeze"), "must forbid refreezing");
        assertTrue(all.contains("freeze.store.default.allowStoreCreation"),
                "must forbid committing store creation");
        assertTrue(all.contains("corral.ignore-patterns.fail"),
                "must forbid disarming the ignore-patterns check");
        assertTrue(all.contains("corral.exclude."),
                "must draw the line around the one subtractive mechanism, or it reads as unsanctioned");
    }

    /**
     * The exclusions clause carries its own limits: permanent, not applicable, not a way to pass,
     * and the same-change tell.
     */
    @Test
    void theExclusionsClauseDrawsTheLineRatherThanAdvertisingAnEscapeRoute() {
        String clause = AntiFixPolicy.clauses().stream()
                .filter(line -> line.contains("corral.exclude."))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no clause mentions corral.exclude."));
        String text = clause.toLowerCase();

        assertTrue(text.contains("permanent"), clause);
        assertTrue(text.contains("does not apply"), clause);
        assertTrue(text.contains("not a way to pass a failing build"), clause);
        assertTrue(text.contains("same change"),
                "the abuse is adding a line in the change that made the rule fail: " + clause);
        assertTrue(text.contains("silencing"), clause);
    }

    @Test
    void baselineEndsWithTheOnlyAcceptableResolution() {
        String last = AntiFixPolicy.clauses().get(AntiFixPolicy.clauses().size() - 1).toLowerCase();

        assertTrue(last.contains("only"), "final clause must state the only acceptable resolution");
        assertTrue(last.contains("genuinely passes"), "final clause: " + last);
    }
}
