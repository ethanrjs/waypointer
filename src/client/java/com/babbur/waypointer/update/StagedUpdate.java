package com.babbur.waypointer.update;

import com.babbur.waypointer.Waypointer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

final class StagedUpdate {

    /** An update whose installer has run this often without replacing the jar is given up on. */
    static final int MAX_INSTALL_ATTEMPTS = 3;
    private static final long MAX_LOG_BYTES = 256 * 1024;

    private static final AtomicBoolean HOOK_REGISTERED = new AtomicBoolean();
    private static volatile StagedUpdate armed;

    private final Path dir;
    final String version;
    final Path jar;
    final String sha512;
    final Path currentJar;
    private int attempts;

    StagedUpdate(Path dir, String version, Path jar, String sha512, Path currentJar) {
        this.dir = dir;
        this.version = version;
        this.jar = jar;
        this.sha512 = sha512;
        this.currentJar = currentJar;
    }

    static Optional<StagedUpdate> load(Path dir) {
        Path file = dir.resolve(UpdateInstaller.PENDING_FILE);
        if (!Files.isRegularFile(file)) return Optional.empty();
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
            String version = properties.getProperty("version");
            String jarName = properties.getProperty("jar");
            String sha512 = properties.getProperty("sha512");
            String current = properties.getProperty("current");
            if (version == null || jarName == null || sha512 == null || current == null
                    || !ModrinthVersionIndex.expectedFileName(jarName, version)) {
                return Optional.empty();
            }
            Path jar = dir.resolve(jarName);
            if (!Files.isRegularFile(jar)) return Optional.empty();
            StagedUpdate update = new StagedUpdate(dir, version, jar, sha512, Path.of(current));
            update.attempts = Integer.parseInt(properties.getProperty("attempts", "0"));
            return Optional.of(update);
        } catch (IOException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    void save() throws IOException {
        Properties properties = new Properties();
        properties.setProperty("version", version);
        properties.setProperty("jar", jar.getFileName().toString());
        properties.setProperty("sha512", sha512);
        properties.setProperty("current", currentJar.toAbsolutePath().toString());
        properties.setProperty("attempts", Integer.toString(attempts));
        Path temp = dir.resolve(UpdateInstaller.PENDING_FILE + ".tmp");
        try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
            properties.store(writer, null);
        }
        UpdateInstaller.move(temp, dir.resolve(UpdateInstaller.PENDING_FILE));
    }

    void discard() {
        if (armed == this) armed = null;
        try {
            Files.deleteIfExists(dir.resolve(UpdateInstaller.PENDING_FILE));
            Files.deleteIfExists(jar);
        } catch (IOException failure) {
            Waypointer.LOGGER.warn("Could not remove the staged Waypointer update", failure);
        }
    }

    void armOnExit() {
        armed = this;
        if (HOOK_REGISTERED.compareAndSet(false, true)) {
            Runtime.getRuntime().addShutdownHook(new Thread(StagedUpdate::launchArmedInstaller,
                    "Waypointer update installer"));
        }
    }

    private static void launchArmedInstaller() {
        StagedUpdate update = armed;
        if (update == null || !Files.isRegularFile(update.dir.resolve(UpdateInstaller.PENDING_FILE))) return;
        try {
            update.launchInstaller();
        } catch (IOException | RuntimeException failure) {
            Waypointer.LOGGER.warn("Could not start the Waypointer update installer", failure);
        }
    }

    /** Counted before the installer starts, so one that never reports back still uses up an attempt. */
    void recordInstallAttempt() throws IOException {
        attempts++;
        save();
    }

    private void launchInstaller() throws IOException {
        recordInstallAttempt();
        Path helperRoot = dir.resolve("installer");
        copyInstallerClasses(helperRoot);
        List<String> command = new ArrayList<>();
        command.add(javaExecutable());
        command.add("-Xmx64m");
        command.add("-Djava.awt.headless=true");
        command.add("-cp");
        command.add(helperRoot.toAbsolutePath().toString());
        command.add(UpdateInstaller.class.getName());
        command.add(Long.toString(ProcessHandle.current().pid()));
        command.add(dir.toAbsolutePath().toString());
        command.add(jar.toAbsolutePath().toString());
        command.add(sha512);
        command.add(currentJar.toAbsolutePath().toString());
        new ProcessBuilder(command)
                .directory(dir.toFile())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(dir.resolve(UpdateInstaller.LOG_FILE).toFile()))
                .redirectInput(ProcessBuilder.Redirect.from(emptyInput()))
                .start();
    }

    /**
     * Copies {@link UpdateInstaller} and every class compiled from it (nested, local and
     * anonymous) out of the mod, so the installer can run after the game, and the mod jar it
     * replaces, have closed. The installer may only use the JDK besides these; the test suite runs
     * a copy made this way in a fresh JVM to hold it to that.
     */
    static void copyInstallerClasses(Path helperRoot) throws IOException {
        Set<String> names = new LinkedHashSet<>();
        collectNestedClasses(UpdateInstaller.class, names);
        // Anonymous classes are not declared members; javac numbers them from 1.
        for (int index = 1; resourceExists(UpdateInstaller.class.getName() + "$" + index); index++) {
            names.add(UpdateInstaller.class.getName() + "$" + index);
        }
        for (String name : names) {
            Path classFile = helperRoot.resolve(name.replace('.', '/') + ".class");
            Files.createDirectories(classFile.getParent());
            try (InputStream in = UpdateInstaller.class.getResourceAsStream(resourceName(name))) {
                if (in == null) throw new IOException("installer class " + name + " is not readable");
                Files.copy(in, classFile, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void collectNestedClasses(Class<?> type, Set<String> names) {
        if (!names.add(type.getName())) return;
        for (Class<?> nested : type.getDeclaredClasses()) collectNestedClasses(nested, names);
    }

    private static boolean resourceExists(String className) {
        return UpdateInstaller.class.getResource(resourceName(className)) != null;
    }

    private static String resourceName(String className) {
        return "/" + className.replace('.', '/') + ".class";
    }

    private java.io.File emptyInput() throws IOException {
        Path empty = dir.resolve("installer").resolve("stdin");
        if (!Files.exists(empty)) {
            try (OutputStream ignored = Files.newOutputStream(empty)) {
            }
        }
        return empty.toFile();
    }

    static String javaExecutable() {
        Optional<String> running = ProcessHandle.current().info().command();
        if (running.isPresent() && Files.isExecutable(Path.of(running.get()))) return running.get();
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        return Path.of(System.getProperty("java.home"), "bin", windows ? "javaw.exe" : "java").toString();
    }

    /**
     * A staged update left by an earlier session. Everything in it was read back from the config
     * folder, so it is only a claim: the caller confirms it against the release listing before
     * arming it. It must also replace the jar that is running, not one in another instance.
     */
    static Optional<StagedUpdate> resumeOrClean(Path dir, String runningVersion, Path runningJar) {
        Optional<StagedUpdate> pending = load(dir);
        Optional<StableVersion> running = StableVersion.parse(runningVersion);
        if (pending.isPresent() && running.isPresent() && pending.get().replaces(runningJar)) {
            Optional<StableVersion> staged = StableVersion.parse(pending.get().version);
            if (staged.isPresent() && staged.get().compareTo(running.get()) > 0) {
                if (pending.get().attempts < MAX_INSTALL_ATTEMPTS) return pending;
                Waypointer.LOGGER.warn("Giving up on Waypointer {}: its installer ran {} times without success",
                        pending.get().version, pending.get().attempts);
            }
        }
        clean(dir);
        return Optional.empty();
    }

    private boolean replaces(Path runningJar) {
        try {
            return runningJar != null && Files.isRegularFile(currentJar)
                    && Files.isSameFile(currentJar, runningJar);
        } catch (IOException unreadable) {
            return false;
        }
    }

    /** Whether this is the listed release file: same version, same checksum, and the jar still has it. */
    boolean isRelease(String listedVersion, String listedSha512) throws IOException {
        return version.equals(listedVersion) && sha512.equals(listedSha512)
                && sha512.equals(UpdateInstaller.sha512(jar));
    }

    /** GitHub's checksum for the same release file, checked as well as Modrinth's. */
    boolean hasSha256(String listedSha256) throws IOException {
        return listedSha256.equals(UpdateInstaller.hash("SHA-256", jar));
    }

    /** Empties the folder except for the previous jar's backup and the installer's log. */
    private static void clean(Path dir) {
        if (!Files.isDirectory(dir)) return;
        Path backup = dir.resolve(UpdateInstaller.BACKUP_DIR);
        Path log = dir.resolve(UpdateInstaller.LOG_FILE);
        boolean kept = false;
        try (Stream<Path> paths = Files.walk(dir)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                boolean keep = path.startsWith(backup)
                        || path.equals(log) && Files.size(path) <= MAX_LOG_BYTES
                        || path.equals(dir) && kept;
                if (keep) kept = true;
                else Files.deleteIfExists(path);
            }
        } catch (IOException failure) {
            Waypointer.LOGGER.debug("Could not clean the Waypointer update folder", failure);
        }
    }
}
