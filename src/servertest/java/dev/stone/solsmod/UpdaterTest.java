package dev.stone.solsmod;

import static dev.stone.solsmod.servertest.ServerTests.check;

import dev.stone.solsmod.servertest.ServerTests;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

public final class UpdaterTest {
    public static void run(ServerTests t) throws Exception {
        Path mods = Files.createTempDirectory("mods with spaces");
        try {
            Path old = Files.writeString(mods.resolve("Solsmod-26.2-fabric-1.99.5.jar"), "old");
            Path legacy = Files.writeString(mods.resolve(old.getFileName() + ".disabled"), "legacy");
            Path other = Files.createFile(mods.resolve("Solsmod-addon.jar.disabled"));
            Path dir = mods.resolve("solsmod-disabled");
            AutoUpdater.archiveDisabled(mods);
            AutoUpdater.archiveDisabled(mods);
            Path first = dir.resolve(legacy.getFileName());
            check(!Files.exists(legacy) && Files.readString(first).equals("legacy"), "move existing backup");
            check(Files.exists(other) && Files.exists(old), "leave other mods and active jar alone");

            Path next = Files.createDirectory(mods.resolve("solsmod-update")).resolve("new.jar");
            Path target = mods.resolve(next.getFileName());
            Path backup = AutoUpdater.backupPath(legacy);
            try {
                AutoUpdater.swap(old, backup, next, target);
                throw new AssertionError("missing download installed");
            } catch (java.nio.file.NoSuchFileException expected) {
                check(Files.readString(old).equals("old"), "restore previous version");
            }
            Files.writeString(next, "new");
            AutoUpdater.swap(old, backup, next, target);
            check(!Files.exists(old) && Files.readString(target).equals("new"), "install new version");
            check(backup.getParent().equals(dir) && Files.readString(backup).equals("old")
                && Files.readString(first).equals("legacy"), "keep both backups");
        } finally {
            try (var paths = Files.walk(mods)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }
}
