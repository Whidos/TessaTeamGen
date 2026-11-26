package com.example.TeamGen;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LcuLocatorTest {

    @Test
    void parsesValidLockfile() {
        LcuLocator.Credentials c = LcuLocator.parseLockfile("LeagueClient:27248:57723:AbC-dEf_123:https\n");
        assertEquals(57723, c.port());
        assertEquals("AbC-dEf_123", c.password());
    }

    @Test
    void credentialsHidePasswordInToString() {
        assertFalse(new LcuLocator.Credentials(1234, "geheim").toString().contains("geheim"));
    }

    @Test
    void rejectsBrokenLockfiles() {
        assertThrows(IllegalArgumentException.class, () -> LcuLocator.parseLockfile(""));
        assertThrows(IllegalArgumentException.class, () -> LcuLocator.parseLockfile("LeagueClient:1:2:3"));
        assertThrows(IllegalArgumentException.class, () -> LcuLocator.parseLockfile("LeagueClient:1:abc:pw:https"));
        assertThrows(IllegalArgumentException.class, () -> LcuLocator.parseLockfile("LeagueClient:1:70000:pw:https"));
        assertThrows(IllegalArgumentException.class, () -> LcuLocator.parseLockfile("LeagueClient:1:1234: :https"));
    }

    @Test
    void parsesInstallPathFromRiotMetadata() {
        String yaml = """
                auto_patching_enabled_by_player: false
                product_install_full_path: "D:/Games/Riot Games/League of Legends"
                product_install_root: "D:/Games/Riot Games"
                """;
        assertEquals(Path.of("D:/Games/Riot Games/League of Legends"),
                LcuLocator.parseInstallPath(yaml).orElseThrow());
    }

    @Test
    void installPathMissingInMetadata() {
        assertTrue(LcuLocator.parseInstallPath("product_install_root: \"C:/Riot Games\"").isEmpty());
    }

    @Test
    void configuredDirectoryWinsOverEverythingElse(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("lockfile"), "LeagueClient:1:4242:testpw:https");
        LcuLocator.Credentials c = new LcuLocator(dir.toString()).find();
        assertEquals(4242, c.port());
        assertEquals("testpw", c.password());
    }

    @Test
    void brokenConfiguredLockfileIsSkipped(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("lockfile"), "kaputt");
        // Darf nicht mit IllegalArgumentException abbrechen: entweder wird ein echter Client gefunden
        // (falls einer läuft) oder es kommt die verständliche "nicht gefunden"-Meldung.
        try {
            LcuLocator.Credentials c = new LcuLocator(dir.toString()).find();
            assertNotEquals(0, c.port());
        } catch (LcuClient.LcuException e) {
            assertEquals(LcuClient.LcuException.Reason.CLIENT_NOT_RUNNING, e.reason());
        }
    }
}
