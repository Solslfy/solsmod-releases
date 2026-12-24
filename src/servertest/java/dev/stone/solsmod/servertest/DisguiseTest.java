package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.CommandNamesTest.says;
import static dev.stone.solsmod.servertest.ServerTests.check;

import java.util.Map;

/** /disguise and /undisguise for somebody else (ops), and /undisguise by whoever is disguised, without permissions. */
final class DisguiseTest {
    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("disguise: an op disguises a player, who can take it off", t -> {
            TestClient op = t.join("HideOp");
            TestClient bob = t.join("Bobby");
            t.command("op HideOp");
            t.safe(op);
            t.safe(bob);
            sees(t, op, bob, "Bobby");
            check(!bob.knowsCommand("disguise") && !bob.knowsCommand("undisguise"), "a player with no disguise is offered the commands");
            says(bob, "disguise Thunder", "Unknown or incomplete command");
            says(bob, "undisguise", "Unknown or incomplete command");

            says(op, "disguise Bobby Thunder", "Bobby now shows as Thunder with no rank. /undisguise Bobby to stop.");
            t.waitFor("Bobby to hear it", () -> bob.wasTold("HideOp disguised you: you now show as Thunder with no rank. /undisguise to stop."));
            sees(t, op, bob, "Thunder");
            sees(t, bob, bob, "Thunder");
            sees(t, bob, op, "HideOp");
            t.waitFor("/undisguise to be offered", () -> bob.knowsCommand("undisguise"));
            check(!bob.knowsCommand("disguise") && !bob.knowsCommand("realname"), "being disguised gave more than /undisguise");

            // only their own disguise, and nobody else's
            says(op, "disguise Lightning", "You now show as Lightning");
            says(bob, "undisguise Lightning", "Incorrect argument for command");
            says(bob, "undisguise HideOp", "Incorrect argument for command");
            says(bob, "disguise Lightning Stormy", "Unknown or incomplete command");
            sees(t, bob, op, "Lightning");

            says(bob, "undisguise", "You show as yourself again");
            sees(t, op, bob, "Bobby");
            t.waitFor("/undisguise to go away", () -> !bob.knowsCommand("undisguise"));
            says(bob, "undisguise", "Unknown or incomplete command");

            // a disguised op isn't given away, and rejoining keeps the disguise and the way out of it
            says(op, "disguise Bobby Thunder", "Bobby now shows as Thunder");
            t.waitFor("Bobby to hear it", () -> bob.wasTold("Lightning disguised you: you now show as Thunder"));
            t.leave(bob);
            TestClient again = t.join("Bobby");
            t.safe(again);
            sees(t, op, again, "Thunder");
            t.waitFor("/undisguise after rejoining", () -> again.knowsCommand("undisguise"));
            says(again, "undisguise", "You show as yourself again");
            sees(t, op, again, "Bobby");
            says(op, "undisguise", "You show as yourself again");
            t.command("deop HideOp");
        });

        tests.put("disguise: ops take disguises off, wrong names and ranks", t -> {
            TestClient op = t.join("HideOp");
            TestClient bob = t.join("Bobby");
            t.command("op HideOp");
            t.safe(op);
            t.safe(bob);

            says(op, "undisguise Bobby", "Bobby isn't disguised");
            says(op, "disguise Nobody Thunder", "No player was found");
            says(op, "disguise Bobby ab", "A name is 3 to 16 letters, numbers or _");
            says(op, "disguise Bobby HideOp", "HideOp is on the server right now, pick another name");
            says(op, "disguise Bobby", "Bobby is on the server right now, pick another name");
            sees(t, op, bob, "Bobby");

            // found by the name they show and by their real one, and a new disguise replaces the old one
            says(op, "disguise Bobby Thunder", "Bobby now shows as Thunder");
            says(op, "disguise Thunder Stormy", "Bobby now shows as Stormy");
            sees(t, op, bob, "Stormy");
            says(op, "undisguise Stormy", "Bobby shows as themselves again");
            t.waitFor("Bobby to hear it", () -> bob.wasTold("HideOp took off your disguise. You show as yourself again"));
            says(op, "disguise Bobby Thunder hiderank", "Bobby now shows as Thunder with no rank");
            says(op, "undisguise Bobby", "Bobby shows as themselves again");
            sees(t, op, bob, "Bobby");

            // yourself by name works like leaving the name out
            says(op, "disguise HideOp Thunder", "You now show as Thunder with no rank");
            says(op, "undisguise HideOp", "You show as yourself again");

            // /execute as: whoever typed it did it, not the player it runs as
            says(op, "execute as Bobby run disguise Cloudy", "Bobby now shows as Cloudy");
            t.waitFor("Bobby to hear it", () -> bob.wasTold("HideOp disguised you: you now show as Cloudy"));
            says(op, "execute as Bobby run undisguise", "Bobby shows as themselves again");
            says(op, "execute as Bobby run disguise HideOp Cloudy", "You now show as Cloudy");
            says(op, "undisguise", "You show as yourself again");

            // the console
            t.command("disguise Bobby Thunder");
            t.waitFor("Bobby to hear it", () -> bob.wasTold("The server disguised you: you now show as Thunder"));
            sees(t, op, bob, "Thunder");
            t.command("undisguise Bobby");
            sees(t, op, bob, "Bobby");

            // showrank keeps the tag; a made rank that may use /disguise only disguises itself
            t.command("solsmod-rank create hider gold");
            t.command("solsmod-rank Bobby hider");
            says(op, "disguise Bobby Thunder showrank", "Bobby now shows as Thunder with their rank");
            t.waitFor("the rank to show", () -> {
                var tab = t.player(bob).getTabListDisplayName();
                return tab != null && tab.getString().equals("[HIDER] Thunder");
            });
            says(bob, "undisguise", "You show as yourself again");
            t.command("solsmod-rank edit hider perm disguise on");
            says(bob, "disguise Thunder", "You now show as Thunder");
            says(bob, "disguise HideOp Stormy", "Incorrect argument for command");
            says(bob, "undisguise HideOp", "Incorrect argument for command");
            sees(t, bob, op, "HideOp");
            // the rank goes, the disguise stays, and so does the way out of it
            t.command("solsmod-rank Bobby none");
            says(bob, "undisguise", "You show as yourself again");
            sees(t, op, bob, "Bobby");

            t.command("solsmod-rank delete hider");
            t.command("deop HideOp");
        });
    }

    /** Waits until this player sees that one under this name. */
    private static void sees(ServerTests t, TestClient viewer, TestClient who, String name) {
        try {
            t.waitFor(name, () -> name.equals(viewer.nameOf(who)));
        } catch (AssertionError e) {
            check(false, viewer.name + " should see " + who.name + " as " + name + ", but sees " + viewer.nameOf(who));
        }
    }
}
