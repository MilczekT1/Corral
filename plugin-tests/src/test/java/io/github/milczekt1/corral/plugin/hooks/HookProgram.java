package io.github.milczekt1.corral.plugin.hooks;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

final class HookProgram {

    static final Path HOOKS = Path.of("..", "plugins", "corral", "hooks");
    static final Path SOURCE = HOOKS.resolve("CommitCheck.java");

    private static final Path CLASSES = Path.of("target", "hook-program");

    private static URLClassLoader loader;

    private HookProgram() {
    }

    static synchronized Class<?> type(String name) {
        try {
            if (loader == null) {
                compile();
                loader = new URLClassLoader(new URL[] {CLASSES.toUri().toURL()}, HookProgram.class.getClassLoader());
            }
            return loader.loadClass(name);
        } catch (IOException | ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Calls the static method of {@code type} with this name and number of parameters. */
    static Object call(Class<?> type, String method, Object... args) {
        return invoke(type, null, method, args);
    }

    /** Calls the instance method of {@code target} with this name and number of parameters. */
    static Object invoke(Object target, String method, Object... args) {
        return invoke(target.getClass(), target, method, args);
    }

    record Result(int exitCode, String stdout) {
    }

    /** Runs {@code commit-check.sh} with bash, as the hook does, with {@code input} on stdin. */
    static Result runScript(Path cwd, Map<String, String> env, String input) {
        return run(cwd, env, input, bash(), HOOKS.resolve("commit-check.sh").toAbsolutePath().toString());
    }

    /** Runs a shell command line, as Claude Code runs a hook's command, with {@code input} on stdin. */
    static Result runShell(Path cwd, Map<String, String> env, String commandLine, String input) {
        return run(cwd, env, input, bash(), "-c", commandLine);
    }

    private static Result run(Path cwd, Map<String, String> env, String input, String... command) {
        try {
            Path output = Files.createTempFile("commit-check-", ".out");
            try {
                ProcessBuilder builder = new ProcessBuilder(command)
                        .directory(cwd.toFile())
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .redirectOutput(output.toFile());
                builder.environment().putAll(env);
                Process process = builder.start();
                try (var stdin = process.getOutputStream()) {
                    stdin.write(input.getBytes(StandardCharsets.UTF_8));
                }
                if (!process.waitFor(120, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    throw new IllegalStateException("commit-check.sh timed out");
                }
                return new Result(process.exitValue(), Files.readString(output, StandardCharsets.UTF_8));
            } finally {
                Files.deleteIfExists(output);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static String bash() {
        return Arrays.stream(System.getenv("PATH").split(java.io.File.pathSeparator))
                .map(entry -> Path.of(entry, "bash"))
                .filter(Files::isExecutable)
                .findFirst()
                .map(Path::toString)
                .orElse("bash");
    }

    /** Creates a {@code type} with the constructor that takes this many parameters. */
    static Object construct(Class<?> type, Object... args) {
        try {
            var constructor = Arrays.stream(type.getDeclaredConstructors())
                    .filter(candidate -> candidate.getParameterCount() == args.length)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(type.getName() + " has no constructor/" + args.length));
            constructor.setAccessible(true);
            return constructor.newInstance(args);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static Object constant(Class<?> type, String field) {
        try {
            var declared = type.getDeclaredField(field);
            declared.setAccessible(true);
            return declared.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object invoke(Class<?> type, Object target, String name, Object... args) {
        Method method = Arrays.stream(type.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals(name) && candidate.getParameterCount() == args.length)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(type.getName() + " has no " + name + "/" + args.length));
        try {
            method.setAccessible(true);
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw new IllegalStateException(e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void compile() throws IOException {
        Files.createDirectories(CLASSES);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int status = compiler.run(null, null, errors,
                "--release", "17", "-Xlint:all", "-Werror", "-proc:none", "-classpath", "",
                "-d", CLASSES.toString(), SOURCE.toString());
        if (status != 0) {
            throw new IllegalStateException("CommitCheck.java does not compile:\n"
                    + errors.toString(StandardCharsets.UTF_8));
        }
    }
}
