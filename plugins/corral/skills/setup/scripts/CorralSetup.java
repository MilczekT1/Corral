import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CorralSetup {

    static final String VERSION = "0.6.2-SNAPSHOT";

    private static final String DOCS_BASE = "https://github.com/MilczekT1/Corral/blob/";

    private static final String USAGE = "usage: java CorralSetup.java <command> [repo] [options]\n"
            + "commands:\n"
            + "  version    print the Corral version and the documentation URL";

    private CorralSetup() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out));
    }

    static int run(String[] args, PrintStream out) {
        try {
            Args parsed = Args.parse(args);
            switch (parsed.command()) {
                case "version" -> version(out);
                default -> throw new SetupException("unknown command: " + parsed.command() + "\n" + USAGE);
            }
            return 0;
        } catch (SetupException e) {
            out.println("error: " + e.getMessage());
            return 2;
        }
    }

    private static void version(PrintStream out) {
        String docs = VERSION.endsWith("-SNAPSHOT") ? DOCS_BASE + "main/" : DOCS_BASE + "v" + VERSION + "/";
        out.println("version: " + VERSION);
        out.println("docs: " + docs);
    }
}

final class SetupException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    SetupException(String message) {
        super(message);
    }
}

record Args(String command, Path repo, Map<String, List<String>> options, Set<String> flags) {

    private static final Set<String> FLAG_NAMES = Set.of("strict");

    static Args parse(String[] args) {
        if (args.length == 0) {
            throw new SetupException("missing command");
        }
        Path repo = Path.of(".");
        Map<String, List<String>> options = new LinkedHashMap<>();
        Set<String> flags = new LinkedHashSet<>();
        boolean repoSeen = false;
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--")) {
                if (repoSeen) {
                    throw new SetupException("unexpected argument: " + arg);
                }
                repo = Path.of(arg);
                repoSeen = true;
            } else if (FLAG_NAMES.contains(arg.substring(2))) {
                flags.add(arg.substring(2));
            } else if (i + 1 < args.length) {
                options.computeIfAbsent(arg.substring(2), k -> new ArrayList<>()).add(args[++i]);
            } else {
                throw new SetupException("missing value for " + arg);
            }
        }
        return new Args(args[0], repo, options, flags);
    }

    String option(String name) {
        List<String> values = options(name);
        return values.isEmpty() ? null : values.get(values.size() - 1);
    }

    List<String> options(String name) {
        return options.getOrDefault(name, List.of());
    }

    boolean flag(String name) {
        return flags.contains(name);
    }
}
