package io.serverloader.backup;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BackupFilterTest {

    @Test
    void runtimeAndHiddenEntriesAreExcluded() {
        assertTrue(BackupFilter.excluded("server.json"));
        assertTrue(BackupFilter.excluded("server.jar"));
        assertTrue(BackupFilter.excluded("paper-26.4.jar"));
        assertTrue(BackupFilter.excluded(".serverloader-process.json"));
        assertTrue(BackupFilter.excluded("logs/latest.log"));
        assertTrue(BackupFilter.excluded("cache/servers/paper.jar"));
        assertTrue(BackupFilter.excluded("libraries/net/fabricmc/fabric-loader/0.20.1/x.jar"));
        assertTrue(BackupFilter.excluded("versions/26.4/server-26.4.jar"));
        assertTrue(BackupFilter.excluded("bundler/run.sh"));
        assertTrue(BackupFilter.excluded("crash-reports/crash.txt"));
    }

    @Test
    void worldConfigsPluginsAndModsAreIncluded() {
        assertFalse(BackupFilter.excluded("world"));
        assertFalse(BackupFilter.excluded("world/level.dat"));
        assertFalse(BackupFilter.excluded("world/region/r.0.0.mca"));
        assertFalse(BackupFilter.excluded("server.properties"));
        assertFalse(BackupFilter.excluded("eula.txt"));
        assertFalse(BackupFilter.excluded("plugins/essentials.jar"));
        assertFalse(BackupFilter.excluded("mods/example.jar"));
        assertFalse(BackupFilter.excluded("config/settings.yml"));
    }
}
