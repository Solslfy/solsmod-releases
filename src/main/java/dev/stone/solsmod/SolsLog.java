package dev.stone.solsmod;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.stone.solsmod.assistant.Assistant;
import java.io.PrintWriter;
import java.io.Serializable;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ClickEvent.OpenFile;
import net.minecraft.network.chat.HoverEvent.ShowText;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Layout;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

public final class SolsLog {
    private static final int MAX = 4000;
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter FILE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static final String[] OURS = new String[]{
        "solsmod", "orbital", "eventdetector", "wirelessredstone", "carpetfix", "dev.stone", "com.stone", "zack858"
    };

    public static void event(String category, String text) {
        add("[" + category + "] " + text);
    }

    private static void add(String text) {
        String line = LocalDateTime.now().format(TIME) + " " + text.replaceAll("sk-[A-Za-z0-9_-]{10,}", "[key hidden]");
        synchronized (LINES) {
            LINES.addLast(line);

            while (LINES.size() > 4000) {
                LINES.removeFirst();
            }
        }
    }

    public static void init() {
        try {
            Logger root = (Logger)LogManager.getRootLogger();
            AbstractAppender app = new AbstractAppender("SolsLog", null, null, true, Property.EMPTY_ARRAY) {
                public void append(LogEvent e) {
                    String name = e.getLoggerName() == null ? "" : e.getLoggerName();
                    boolean ours = false;
                    String low = name.toLowerCase(Locale.ROOT);

                    for (String o : SolsLog.OURS) {
                        if (low.contains(o)) {
                            ours = true;
                            break;
                        }
                    }

                    if (ours || e.getLevel().isMoreSpecificThan(Level.WARN)) {
                        StringBuilder b = new StringBuilder();
                        b.append('[')
                            .append(e.getLevel())
                            .append("] [")
                            .append(name.isEmpty() ? "?" : name)
                            .append("] ")
                            .append(e.getMessage() == null ? "" : e.getMessage().getFormattedMessage());
                        Throwable t = e.getThrown();
                        if (t != null) {
                            StringWriter sw = new StringWriter();
                            t.printStackTrace(new PrintWriter(sw));
                            String st = sw.toString();
                            b.append('\n').append(st.length() > 6000 ? st.substring(0, 6000) + "\n   ..." : st);
                        }

                        SolsLog.add(b.toString());
                    }
                }
            };
            app.start();
            root.addAppender(app);
        } catch (Throwable var2) {
            SolsMod.LOGGER.warn("Solsmod log capture unavailable: {}", var2.toString());
        }

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 100 == 0) {
                double mspt = server.getCurrentSmoothedTickTime();
                if (mspt > 50.0) {
                    event("lag", String.format("server tick %.1f ms (over 50 = lag), %d NPCs, %d entities", mspt, npcCount(server), entityCount(server)));
                }
            }
        });
    }

    private static int npcCount(MinecraftServer server) {
        int n = 0;

        for (ServerLevel l : server.getAllLevels()) {
            for (Entity e : l.getAllEntities()) {
                if (e.entityTags().contains("solsmod_npc")) {
                    n++;
                }
            }
        }

        return n;
    }

    private static int entityCount(MinecraftServer server) {
        int n = 0;

        for (ServerLevel l : server.getAllLevels()) {
            for (Entity ignored : l.getAllEntities()) {
                n++;
            }
        }

        return n;
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("solsmod-log")
                        .executes(c -> export((CommandSourceStack)c.getSource())))
                    .then(Commands.literal("export").executes(c -> export((CommandSourceStack)c.getSource()))))
                .then(Commands.literal("clear").executes(c -> {
                    synchronized (LINES) {
                        LINES.clear();
                    }

                    ((CommandSourceStack)c.getSource()).sendSuccess(() -> Component.literal("Solsmod log cleared.").withStyle(ChatFormatting.GRAY), false);
                    return 1;
                }))
        );
    }

    private static int export(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        List<String> copy;
        synchronized (LINES) {
            copy = new ArrayList<>(LINES);
        }

        StringBuilder out = new StringBuilder();
        String version = FabricLoader.getInstance().getModContainer("solsmod").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
        out.append("Solsmod log, exported ")
            .append(LocalDateTime.now())
            .append('\n')
            .append("Solsmod ")
            .append(version)
            .append(", Minecraft ")
            .append(SharedConstants.getCurrentVersion().name())
            .append('\n')
            .append(
                String.format("Server tick now: %.1f ms, NPCs: %d, entities: %d%n", server.getCurrentSmoothedTickTime(), npcCount(server), entityCount(server))
            )
            .append("Assistant: ")
            .append(Assistant.enabled() ? "on" : "off")
            .append('\n')
            .append("\n=== Settings ===\n")
            .append(SolsCommands.settingsDump())
            .append("\n=== Log (oldest first, ")
            .append(copy.size())
            .append(" lines) ===\n");

        for (String l : copy) {
            out.append(l).append('\n');
        }

        try {
            Path dir = FabricLoader.getInstance().getGameDir().resolve("solsmod-logs");
            Files.createDirectories(dir);
            Path file = dir.resolve("solsmod-log-" + LocalDateTime.now().format(FILE) + ".txt");
            Files.writeString(file, out.toString(), StandardCharsets.UTF_8);
            Component link = Component.literal(file.getFileName().toString())
                .withStyle(
                    s -> s.withColor(ChatFormatting.AQUA)
                        .withUnderlined(true)
                        .withClickEvent(new OpenFile(file.toAbsolutePath().toString()))
                        .withHoverEvent(new ShowText(Component.literal("Click to open")))
                );
            Component folder = Component.literal("[open folder]")
                .withStyle(s -> s.withColor(ChatFormatting.GRAY).withUnderlined(true).withClickEvent(new OpenFile(dir.toAbsolutePath().toString())));
            src.sendSuccess(
                () -> Component.literal("Saved " + copy.size() + " log lines: ").withStyle(ChatFormatting.GREEN).append(link).append(" ").append(folder), false
            );
            return 1;
        } catch (Exception var9) {
            src.sendFailure(Component.literal("Couldn't save the log: " + var9.getMessage()));
            return 0;
        }
    }

    private SolsLog() {
    }
}
