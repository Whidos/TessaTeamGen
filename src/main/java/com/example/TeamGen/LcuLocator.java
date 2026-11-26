package com.example.TeamGen;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Findet Port und Passwort der lokalen League-Client-API (LCU).
 * <p>
 * Beides steht im {@code lockfile} im Installationsordner und ändert sich bei jedem Client-Start,
 * deshalb wird die Datei bei jedem Aufruf neu gelesen. Gesucht wird in dieser Reihenfolge:
 * <ol>
 *     <li>Ordner aus {@code lcu.install-dir} (falls gesetzt)</li>
 *     <li>Ordner des laufenden Prozesses {@code LeagueClientUx.exe} / {@code LeagueClient.exe}</li>
 *     <li>Installationspfad aus den Riot-Metadaten unter {@code %ProgramData%}</li>
 *     <li>{@code <Laufwerk>:\Riot Games\League of Legends} auf jedem Laufwerk</li>
 * </ol>
 */
@Component
public class LcuLocator {

    private static final Logger log = LoggerFactory.getLogger(LcuLocator.class);

    private static final List<String> CLIENT_EXECUTABLES = List.of("leagueclientux.exe", "leagueclient.exe");
    private static final Pattern INSTALL_PATH =
            Pattern.compile("(?m)^\\s*product_install_full_path:\\s*\"?([^\"\\r\\n]+?)\"?\\s*$");

    /** Zugangsdaten zur LCU. {@link #toString()} verbirgt das Passwort, damit es nicht in Logs landet. */
    public record Credentials(int port, String password) {
        @Override
        public String toString() {
            return "Credentials[port=" + port + ", password=***]";
        }
    }

    private final String configuredInstallDir;

    public LcuLocator(@Value("${lcu.install-dir:}") String configuredInstallDir) {
        this.configuredInstallDir = configuredInstallDir == null ? "" : configuredInstallDir.trim();
    }

    public Credentials find() {
        Stream<Supplier<Stream<Path>>> sources = Stream.of(
                this::configuredDir,
                LcuLocator::runningClientDirs,
                LcuLocator::metadataDir,
                LcuLocator::defaultDirs
        );
        // flatMap ist lazy: spätere Quellen werden nur durchsucht, wenn die früheren nichts liefern
        return sources
                .flatMap(Supplier::get)
                .distinct()
                .map(LcuLocator::readLockfile)
                .flatMap(Optional::stream)
                .findFirst()
                .orElseThrow(() -> new LcuClient.LcuException(LcuClient.LcuException.Reason.CLIENT_NOT_RUNNING,
                        "League-Client nicht gefunden. Läuft er auf diesem PC und bist du eingeloggt?"));
    }

    /** Liest {@code name:pid:port:passwort:protokoll}. */
    static Credentials parseLockfile(String content) {
        String[] parts = content.trim().split(":");
        if (parts.length != 5) {
            throw new IllegalArgumentException("Lockfile hat " + parts.length + " statt 5 Teile.");
        }
        int port;
        try {
            port = Integer.parseInt(parts[2]);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Ungültiger Port im Lockfile.", e);
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Port außerhalb des gültigen Bereichs: " + port);
        }
        if (parts[3].isBlank()) {
            throw new IllegalArgumentException("Passwort im Lockfile ist leer.");
        }
        return new Credentials(port, parts[3]);
    }

    /** Liest {@code product_install_full_path} aus Riots {@code product_settings.yaml}. */
    static Optional<Path> parseInstallPath(String yaml) {
        Matcher m = INSTALL_PATH.matcher(yaml);
        if (!m.find()) return Optional.empty();
        return toPath(m.group(1).trim());
    }

    private static Optional<Credentials> readLockfile(Path dir) {
        Path lockfile = dir.resolve("lockfile");
        if (!Files.isRegularFile(lockfile)) return Optional.empty();
        try {
            return Optional.of(parseLockfile(Files.readString(lockfile)));
        } catch (IOException | IllegalArgumentException e) {
            log.debug("Lockfile {} nicht lesbar: {}", lockfile, e.getMessage());
            return Optional.empty();
        }
    }

    private Stream<Path> configuredDir() {
        return toPath(configuredInstallDir).stream();
    }

    private static Stream<Path> runningClientDirs() {
        try {
            return ProcessHandle.allProcesses()
                    .map(p -> p.info().command())
                    .flatMap(Optional::stream)
                    .map(LcuLocator::toPath)
                    .flatMap(Optional::stream)
                    .filter(p -> p.getFileName() != null
                            && CLIENT_EXECUTABLES.contains(p.getFileName().toString().toLowerCase(Locale.ROOT)))
                    .map(Path::getParent)
                    .filter(p -> p != null)
                    .toList()   // Prozessliste sofort auswerten, sie kann sich sonst während des Streams ändern
                    .stream();
        } catch (SecurityException | UnsupportedOperationException e) {
            log.debug("Prozessliste nicht verfügbar: {}", e.getMessage());
            return Stream.empty();
        }
    }

    private static Stream<Path> metadataDir() {
        String programData = System.getenv("ProgramData");
        Path settings = Path.of(programData == null ? "C:\\ProgramData" : programData,
                "Riot Games", "Metadata", "league_of_legends.live", "league_of_legends.live.product_settings.yaml");
        if (!Files.isRegularFile(settings)) return Stream.empty();
        try {
            return parseInstallPath(Files.readString(settings)).stream();
        } catch (IOException e) {
            log.debug("Riot-Metadaten nicht lesbar: {}", e.getMessage());
            return Stream.empty();
        }
    }

    private static Stream<Path> defaultDirs() {
        return Stream.of(File.listRoots())
                .map(root -> root.toPath().resolve("Riot Games").resolve("League of Legends"));
    }

    private static Optional<Path> toPath(String value) {
        if (value == null || value.isBlank()) return Optional.empty();
        try {
            return Optional.of(Path.of(value));
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }
}
