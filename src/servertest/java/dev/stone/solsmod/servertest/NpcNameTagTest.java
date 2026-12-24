package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import dev.stone.solsmod.assistant.AssistantPlayer;
import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.Mannequin;

/** NPC name tags don't show through floors and walls: players are told the NPC sneaks, the server's NPC doesn't. */
final class NpcNameTagTest {
    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("npc name tags: hidden behind walls", t -> {
            TestClient c = t.join("TagViewer");
            t.safe(c);
            for (String tag : new String[] {"solsmod_npc", "solsmod_sub_npc"}) {
                Mannequin npc = t.fromServer(() -> {
                    var level = t.player(c).level();
                    Mannequin m = new Mannequin(EntityTypes.MANNEQUIN, level);
                    m.snapTo(t.player(c).getX() + 2, t.player(c).getY(), t.player(c).getZ(), 0.0F, 0.0F);
                    m.setCustomName(Component.literal("Tagged"));
                    m.setCustomNameVisible(true);
                    m.setNoGravity(true);
                    m.setInvulnerable(true);
                    m.addTag(tag);
                    level.addFreshEntity(m);
                    return m;
                });
                t.waitFor("the " + tag + " to show up", () -> c.sees(npc.getId()));
                sleep(500);
                check(c.seesSneaking(npc.getId()), tag + ": its name shows through walls");
                // a change to the same flags (glowing) must not bring the name back through walls
                t.onServer(() -> npc.setGlowingTag(true));
                sleep(500);
                check(c.seesSneaking(npc.getId()), tag + ": its name shows through walls after its flags changed");
                t.onServer(() -> {
                    check(!npc.isShiftKeyDown(), tag + " really sneaks on the server");
                    npc.discard();
                });
            }

            // the Assistant is an NPC too, a fake player
            t.command("solsmod-setting assistant true");
            t.waitFor("the Assistant to show up", () -> assistant(t) != null && c.sees(assistant(t).getId()));
            sleep(500);
            boolean hidden = c.seesSneaking(t.fromServer(() -> assistant(t).getId()));
            t.command("solsmod-setting assistant false");
            check(hidden, "the Assistant's name shows through walls");
        });
    }

    private static ServerPlayer assistant(ServerTests t) {
        return t.server.getPlayerList().getPlayers().stream().filter(p -> p instanceof AssistantPlayer).findFirst().orElse(null);
    }
}
