package io.github.milczekt1.corral.doc;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.experimental.UtilityClass;

@UtilityClass
public class RuleRegistry {

    private static final Map<String, RuleDoc> DOCS = new ConcurrentHashMap<>();

    private static final Map<String, String> REPLACEMENTS = new ConcurrentHashMap<>();

    public static void register(RuleDoc doc) {
        RuleDoc alreadyUnderThisId = DOCS.putIfAbsent(doc.id(), doc);

        if (alreadyUnderThisId == null) {
            return;
        }

        boolean sameDocumentationWordForWord = alreadyUnderThisId.equals(doc);
        if (sameDocumentationWordForWord) {
            return;
        }

        throw new IllegalStateException(
                "Duplicate rule id '" + doc.id() + "': two rules claim it with different"
                        + " documentation. Rule ids are freeze-store keys and must be globally"
                        + " unique — registering the identical doc again is fine, this is not."
                        + "\n  already registered: " + alreadyUnderThisId
                        + "\n  rejected:           " + doc);
    }

    public static void registerRetirement(String retiredId, String replacementId) {
        REPLACEMENTS.put(retiredId, replacementId);
    }

    public static Optional<String> replacementOf(String retiredId) {
        return Optional.ofNullable(REPLACEMENTS.get(retiredId));
    }

    public static Optional<RuleDoc> find(String ruleDescription) {
        return ruleDescription == null
                ? Optional.empty()
                : Optional.ofNullable(DOCS.get(ruleDescription));
    }

    public static List<RuleDoc> all() {
        return DOCS.values().stream().sorted(Comparator.comparing(RuleDoc::id)).toList();
    }
}
