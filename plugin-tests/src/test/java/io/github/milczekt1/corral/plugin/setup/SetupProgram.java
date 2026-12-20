package io.github.milczekt1.corral.plugin.setup;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

final class SetupProgram {

    static final Path SOURCE =
            Path.of("..", "plugins", "corral", "skills", "setup", "scripts", "CorralSetup.java");

    private static final Path CLASSES = Path.of("target", "setup-program");

    private static URLClassLoader loader;
    private static Method runMethod;

    private SetupProgram() {
    }

    record Result(int exitCode, String output) {

        List<String> lines() {
            return output.lines().toList();
        }

        /** The indented lines under the check line that starts with {@code line}, such as {@code [4]}. */
        String details(String line) {
            StringBuilder details = new StringBuilder();
            boolean inside = false;
            for (String text : lines()) {
                if (text.startsWith("[")) {
                    inside = text.startsWith(line);
                } else if (inside && text.startsWith("    ")) {
                    details.append(text).append('\n');
                }
            }
            return details.toString();
        }
    }

    static synchronized Result run(String... args) {
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            try (PrintStream out = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
                int exit = (int) runMethod().invoke(null, args, out);
                out.flush();
                return new Result(exit, buffer.toString(StandardCharsets.UTF_8));
            }
        } catch (InvocationTargetException e) {
            throw new IllegalStateException(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static Result runProcess(Path workDir, Map<String, String> env, String... args) {
        try {
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            List<String> command = new java.util.ArrayList<>(List.of(java, SOURCE.toAbsolutePath().toString()));
            command.addAll(List.of(args));
            Path outputFile = Files.createTempFile("corral-setup-", ".out");
            try {
                ProcessBuilder builder = new ProcessBuilder(command)
                        .directory(workDir.toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(outputFile.toFile());
                builder.environment().putAll(env);
                Process process = builder.start();
                process.getOutputStream().close();
                if (!process.waitFor(30, TimeUnit.MINUTES)) {
                    process.destroyForcibly();
                    throw new IllegalStateException("timed out after 30 minutes: " + command);
                }
                return new Result(process.exitValue(), Files.readString(outputFile, StandardCharsets.UTF_8));
            } finally {
                Files.deleteIfExists(outputFile);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    static synchronized Class<?> type(String name) {
        try {
            if (loader == null) {
                compile();
                loader = new URLClassLoader(new URL[] {CLASSES.toUri().toURL()}, SetupProgram.class.getClassLoader());
            }
            return loader.loadClass(name);
        } catch (IOException | ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Calls a static method of the program; a runtime exception it throws is rethrown as it is. */
    static Object call(String type, String method, Class<?>[] types, Object... args) {
        try {
            Method declared = type(type).getDeclaredMethod(method, types);
            declared.setAccessible(true);
            return declared.invoke(null, args);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static Object newRecord(String type, Object... components) {
        try {
            Constructor<?> canonical = type(type).getDeclaredConstructors()[0];
            canonical.setAccessible(true);
            return canonical.newInstance(components);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static Object component(Object record, String name) {
        try {
            Method accessor = record.getClass().getDeclaredMethod(name);
            accessor.setAccessible(true);
            return accessor.invoke(record);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static Object constant(String enumType, String name) {
        return Arrays.stream(type(enumType).getEnumConstants()).filter(value -> value.toString().equals(name))
                .findFirst().orElseThrow();
    }

    private static Method runMethod() {
        if (runMethod == null) {
            try {
                runMethod = type("CorralSetup").getDeclaredMethod("run", String[].class, PrintStream.class);
                runMethod.setAccessible(true);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        return runMethod;
    }

    private static void compile() throws IOException {
        Files.createDirectories(CLASSES);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int status = compiler.run(null, null, errors,
                "--release", "17", "-Xlint:all", "-Werror", "-proc:none", "-classpath", "",
                "-d", CLASSES.toString(), SOURCE.toString());
        if (status != 0) {
            throw new IllegalStateException("CorralSetup.java does not compile:\n"
                    + errors.toString(StandardCharsets.UTF_8));
        }
    }
}
