package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * The empires of one galaxy (`Age.EMPIRE`): their soldiers, their vassals and the tribute, and the unrest of aliens who are ruled.
 * Tribute is made for the time someone plays, never taken out of anyone's things, and a player only becomes a vassal by saying so.
 */
final class Empires {
    static final int MOST_SOLDIERS = 20;
    static final int MOST_VASSALS = 8;
    /** At most this many soldiers go along, and stand on one planet. */
    private static final int ALONG = 8;
    private static final int GARRISON = 6;
    static final int TRIBUTE_EVERY = 20 * 60 * 20;
    /** Someone who submitted while they were invaded stays at least this long, in ticks of playing. */
    static final int SWORN = 20 * 60 * 30;
    static final int UPRISING_LASTS = 20 * 60 * 10;
    static final List<Cost> SOLDIER = List.of(new Cost("iron_ingot", 6), new Cost("redstone", 2), new Cost("gold_ingot", 1));

    private final Galaxy galaxy;
    /** An open question to someone to become a vassal: who asks, its number (the buttons in chat only answer their own question), and until when (server ticks). */
    private record Ask(UUID by, int number, int until) {
    }

    private static final int ASK_LASTS = 20 * 60 * 2;
    /** The same player can only be asked again by the same lord after this long, in ticks. */
    private static final int ASK_AGAIN = 20 * 60 * 5;
    /** By who was asked, until they answer or the server restarts. */
    private final Map<UUID, Ask> asked = new HashMap<>();
    /** When someone can ask someone again, by both their ids (server ticks). */
    final Map<String, Integer> asks = new HashMap<>();
    private int number;

    Empires(Galaxy galaxy) {
        this.galaxy = galaxy;
    }

    // ------------------------------------------------------------------ who belongs to whom

    Empire of(UUID who) {
        Civ c = who == null ? null : this.galaxy.civ(who);
        return c == null ? null : c.empire;
    }

    /** Is this planet of theirs, or of a vassal of theirs? */
    boolean rules(UUID lord, Planet planet) {
        if (planet.destroyed || lord == null) {
            return false;
        }
        if (planet.owner == null) {
            return planet.aliens != null && lord.equals(planet.town.lord);
        }
        Civ owner = this.galaxy.civ(planet.owner);
        return lord.equals(planet.owner) || owner != null && lord.equals(owner.lord);
    }

    List<Planet> realm(UUID lord) {
        return this.galaxy.planets().stream().filter(p -> this.rules(lord, p)).toList();
    }

    /** The alien planets whose people live under this player: conquered ones, and vassals. */
    List<Planet> subjects(UUID lord) {
        return this.realm(lord).stream().filter(p -> p.aliens != null && !p.town.gone && (p.owner == null || lord.equals(p.owner))).toList();
    }

    List<Civ> vassals(UUID lord) {
        return this.galaxy.civs().stream().filter(c -> lord.equals(c.lord)).toList();
    }

    int vassalCount(UUID lord) {
        return this.vassals(lord).size() + (int) this.galaxy.planets().stream().filter(p -> p.alien() && lord.equals(p.town.lord)).count();
    }

    /** Does this player have a finished Citadel on a planet of theirs? */
    boolean citadel(UUID lord) {
        return this.galaxy.planets().stream().anyMatch(p -> !p.destroyed && p.citadel != null && lord.equals(p.owner));
    }

    int mostSoldiers(UUID lord) {
        return Math.min(MOST_SOLDIERS, 4 + 2 * this.galaxy.ownedBy(lord).size() + 2 * this.vassalCount(lord) + (this.citadel(lord) ? 6 : 0));
    }

    /** Do these two belong to one empire: a lord and their vassal, or two vassals of the same lord? */
    boolean linked(UUID a, UUID b) {
        Civ x = this.galaxy.civ(a);
        Civ y = this.galaxy.civ(b);
        return x != null && y != null && (a.equals(y.lord) || b.equals(x.lord) || x.lord != null && x.lord.equals(y.lord));
    }

    /** Why these two can't attack each other, or null when they can. */
    String bound(Civ by, Planet planet) {
        if (planet.owner == null) {
            UUID lord = planet.aliens == null ? null : planet.town.lord;
            return lord == null ? null : lord.equals(by.id) ? "The " + planet.aliens.title + " of " + planet.name + " are your vassals. /galaxy empire lets them go"
                : lord.equals(by.lord) ? "The " + planet.aliens.title + " of " + planet.name + " serve the same empire as you" : null;
        }
        Civ owner = this.galaxy.civ(planet.owner);
        return owner == null ? null : by.id.equals(owner.lord) ? owner.name() + " is your vassal. /galaxy empire lets them go"
            : owner.id.equals(by.lord) ? "You're " + owner.name() + "'s vassal. Break free first: /galaxy vassal leave"
            : by.lord != null && by.lord.equals(owner.lord) ? "You and " + owner.name() + " serve the same empire" : null;
    }

    // ------------------------------------------------------------------ founding one

    /** Why this can't be an empire's name, or null when it can. */
    String badName(Civ by, String name) {
        return !name.matches("[\\p{L}\\p{N} '_-]{3,24}") ? "Use 3 to 24 letters, numbers, spaces or -"
            : this.galaxy.civs().stream().anyMatch(c -> c != by && c.empire != null && c.empire.name.equalsIgnoreCase(name)) ? "There's already an empire called " + name : null;
    }

    boolean found(ServerPlayer p, Civ c, String name, DyeColor color) {
        String clean = name.trim().replaceAll("\\s+", " ");
        String no = c.age.ordinal() < Age.EMPIRE.ordinal() && !p.isCreative() ? "Reach the " + Age.EMPIRE.title + " first (/galaxy)" : c.lord != null ? "You're a vassal: break free first with /galaxy vassal leave"
            : c.empire != null ? "You already have an empire" : this.badName(c, clean);
        if (no != null) {
            Galaxy.say(p, no, ChatFormatting.RED);
            return false;
        }
        c.empire = new Empire(clean, color);
        this.galaxy.changed();
        this.galaxy.save(true);
        this.galaxy.players().forEach(x -> x.sendSystemMessage(Component.literal(this.galaxy.actor(c) + " founded an empire: ").withStyle(ChatFormatting.GOLD).append(named(c.empire))));
        Galaxy.title(p, c.empire.name, "Your empire begins. Recruit soldiers in /galaxy empire", ChatFormatting.GOLD);
        p.level().playSound(null, p.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0F, 1.0F);
        return true;
    }

    static MutableComponent named(Empire e) {
        return Component.literal(e.name).withStyle(s -> s.withColor(e.color.getTextColor()).withBold(true));
    }

    /** They start over: their empire falls, their vassals are free, and they're nobody's vassal. */
    void fall(Civ c) {
        c.lord = null;
        c.sworn = 0;
        this.asked.remove(c.id);
        this.asked.values().removeIf(a -> a.by.equals(c.id));
        this.vassals(c.id).forEach(v -> this.free(v, this.galaxy.actor(c) + "'s empire fell"));
        for (Planet p : this.galaxy.planets()) {
            if (p.aliens != null && c.id.equals(p.town.lord)) {
                p.town.lord = null;
                p.town.unrest = 0;
            }
        }
        this.soldiers(c.id).forEach(Fighter::leave);
        c.empire = null;
        c.standings.clear();
        this.galaxy.changed();
    }

    private void free(Civ vassal, String why) {
        vassal.lord = null;
        vassal.sworn = 0;
        this.galaxy.changed();
        ServerPlayer p = this.galaxy.online(vassal.id);
        if (p != null) {
            Galaxy.say(p, why + ": you're nobody's vassal any more", ChatFormatting.YELLOW);
        }
    }

    // ------------------------------------------------------------------ vassals

    /** Asks another player to become a vassal. */
    boolean ask(ServerPlayer p, Civ c, Civ other) {
        ServerPlayer them = other == null ? null : this.galaxy.online(other.id);
        boolean here = them != null && !Vanish.is(them);
        String no = c.empire == null ? "Found an empire first: /galaxy empire" : other == null ? null : other == c ? "That's you"
            : c.id.equals(other.lord) ? other.name() + " is your vassal already" : other.lord != null ? other.name() + " is someone else's vassal"
            : other.empire != null ? other.name() + " has an empire of their own" : !here ? other.name() + " isn't here right now"
            : this.vassalCount(c.id) >= MOST_VASSALS ? "You have " + MOST_VASSALS + " vassals: that's as many as an empire can hold" : null;
        if (no != null || other == null) {
            if (no != null) {
                Galaxy.say(p, no, ChatFormatting.RED);
            }
            return false;
        }
        int now = this.galaxy.server.getTickCount();
        Ask open = this.asked.get(other.id);
        int again = this.asks.getOrDefault(c.id + " " + other.id, 0) - now;
        if (open != null && open.until > now || again > 0) {
            Galaxy.say(p, open != null && open.until > now ? open.by.equals(c.id) ? "You asked " + other.name() + " already: wait for their answer" : other.name() + " is still thinking about someone else's offer. Try again in 2 minutes"
                : "You asked " + other.name() + " a moment ago. You can ask again in " + Galaxy.minutes(again), ChatFormatting.RED);
            return false;
        }
        Ask ask = new Ask(c.id, ++this.number, now + ASK_LASTS);
        this.asked.put(other.id, ask);
        this.asks.values().removeIf(t -> t <= now);
        this.asks.put(c.id + " " + other.id, now + ASK_AGAIN);
        them.sendSystemMessage(Component.literal(this.galaxy.actor(c) + " asks you to become a vassal of ").withStyle(ChatFormatting.YELLOW).append(named(c.empire))
            .append(Component.literal(". You keep your planets and everything on them, you can't attack each other, and their soldiers help to guard you. They get a small tribute for the time you play: nothing is taken from you. ").withStyle(ChatFormatting.GRAY))
            .append(button("[Accept]", ChatFormatting.GREEN, "/galaxy vassal accept " + ask.number)).append(" ").append(button("[No]", ChatFormatting.RED, "/galaxy vassal refuse " + ask.number)));
        Galaxy.say(p, "You asked " + other.name() + " to become your vassal. They have to accept it", ChatFormatting.GREEN);
        return true;
    }

    private static MutableComponent button(String text, ChatFormatting color, String command) {
        return Component.literal(text).withStyle(s -> s.withColor(color).withBold(true).withClickEvent(new ClickEvent.RunCommand(command)));
    }

    /** `number` is the question they answer, or 0 for whichever is open. */
    boolean answer(ServerPlayer p, Civ c, boolean yes, int number) {
        Ask ask = this.asked.get(c.id);
        if (ask != null && ask.until <= this.galaxy.server.getTickCount()) {
            this.asked.remove(c.id);
            ask = null;
        }
        if (number != 0 && (ask == null || ask.number != number)) {
            Galaxy.say(p, "That offer isn't open any more", ChatFormatting.RED);
            return false;
        }
        Civ lord = ask == null ? null : this.galaxy.civ(ask.by);
        this.asked.remove(c.id);
        if (lord == null || lord.empire == null) {
            Galaxy.say(p, "Nobody asked you to become a vassal", ChatFormatting.RED);
            return false;
        }
        ServerPlayer them = this.galaxy.online(lord.id);
        if (!yes) {
            Galaxy.say(p, "You said no to " + lord.name(), ChatFormatting.YELLOW);
            if (them != null) {
                Galaxy.say(them, this.galaxy.actor(c) + " doesn't want to be your vassal", ChatFormatting.YELLOW);
            }
            return true;
        }
        if (c.empire != null || c.lord != null || this.vassalCount(lord.id) >= MOST_VASSALS) {
            Galaxy.say(p, c.empire != null ? "You have an empire of your own" : c.lord != null ? "You're a vassal already" : lord.name() + " can't have more vassals", ChatFormatting.RED);
            return false;
        }
        this.swear(c, lord, 0);
        return true;
    }

    private void swear(Civ c, Civ lord, int sworn) {
        c.lord = lord.id;
        c.sworn = sworn;
        // whatever the two were doing to each other ends with it
        this.galaxy.invasions.stream().filter(i -> this.galaxy.civ(i.attacker) != null && this.bound(this.galaxy.civ(i.attacker), i.planet) != null).toList().forEach(i -> i.settle(this.galaxy.actor(c) + " serves " + this.galaxy.actor(lord) + " now"));
        this.galaxy.changed();
        this.galaxy.save(true);
        this.galaxy.players().forEach(x -> x.sendSystemMessage(Component.literal(this.galaxy.actor(c) + " is a vassal of ").withStyle(ChatFormatting.GOLD).append(named(lord.empire)).append(Component.literal(" now").withStyle(ChatFormatting.GOLD))));
        ServerPlayer p = this.galaxy.online(c.id);
        if (p != null) {
            Galaxy.say(p, sworn > 0 ? "You can break free after " + Galaxy.minutes(sworn) + " of playing: /galaxy vassal leave" : "You can break free whenever you want: /galaxy vassal leave", ChatFormatting.GRAY);
        }
    }

    /** The owner of an invaded planet gives in: the attack ends, and they keep the planet as a vassal. */
    boolean submit(ServerPlayer p, Civ c) {
        Invasion attack = this.galaxy.invasions.stream().filter(i -> !i.crack && c.id.equals(i.planet.owner) && this.of(i.attacker) != null).findFirst().orElse(null);
        String no = attack == null ? "Nobody with an empire is invading you" : c.empire != null ? "You have an empire of your own: defend it" : c.lord != null ? "You're a vassal already"
            : this.vassalCount(attack.attacker) >= MOST_VASSALS ? "They can't have more vassals" : null;
        if (no != null) {
            Galaxy.say(p, no, ChatFormatting.RED);
            return false;
        }
        Civ lord = this.galaxy.civ(attack.attacker);
        attack.settle(this.galaxy.actor(c) + " gave in and keeps " + attack.planet.name);
        this.swear(c, lord, SWORN);
        return true;
    }

    /** Someone with an empire invades this planet: says to its owner how to end it, or to its lord that a vassal needs help. */
    void threatened(Invasion attack) {
        Civ owner = this.galaxy.civ(attack.planet.owner);
        ServerPlayer p = owner == null ? null : this.galaxy.online(owner.id);
        ServerPlayer by = this.galaxy.server.getPlayerList().getPlayer(attack.attacker);
        boolean hidden = by != null && Vanish.is(by); // its name would say who they are
        if (p != null && !attack.crack && this.of(attack.attacker) != null && owner.empire == null && owner.lord == null) {
            p.sendSystemMessage(Component.literal("Don't want to fight? Give in: you keep your planet and become a vassal of ").withStyle(ChatFormatting.GRAY).append(hidden ? Component.literal("their empire") : named(this.of(attack.attacker)))
                .append(Component.literal(". ").withStyle(ChatFormatting.GRAY)).append(button("[Give in]", ChatFormatting.YELLOW, "/galaxy vassal submit")));
        }
        ServerPlayer lord = this.galaxy.online(owner != null ? owner.lord : attack.planet.town != null ? attack.planet.town.lord : null);
        if (lord != null) {
            Galaxy.say(lord, "Your vassals on " + attack.planet.name + " are under attack: your soldiers guard them, and could use your help", ChatFormatting.RED);
        }
    }

    boolean leave(ServerPlayer p, Civ c) {
        Civ lord = this.galaxy.civ(c.lord);
        if (c.lord == null || c.sworn > 0) {
            Galaxy.say(p, c.lord == null ? "You're nobody's vassal" : "You gave in to " + lord.name() + ": you can break free after " + Galaxy.minutes(c.sworn) + " more of playing", ChatFormatting.RED);
            return false;
        }
        c.lord = null;
        this.galaxy.changed();
        this.galaxy.save(true);
        this.galaxy.announce(this.galaxy.actor(c) + " broke free from " + (lord == null ? "their lord" : lord.empire == null ? this.galaxy.actor(lord) : lord.empire.name) + "!", ChatFormatting.GOLD);
        return true;
    }

    /** A lord lets a vassal go. */
    boolean release(ServerPlayer p, Civ c, Civ vassal) {
        if (vassal == null || !c.id.equals(vassal.lord)) {
            Galaxy.say(p, vassal == null ? "No such player here" : vassal.name() + " isn't your vassal", ChatFormatting.RED);
            return false;
        }
        this.free(vassal, this.galaxy.actor(c) + " let you go");
        this.galaxy.save(true);
        Galaxy.say(p, vassal.name() + " is free again", ChatFormatting.YELLOW);
        return true;
    }

    boolean release(ServerPlayer p, Civ c, Planet planet) {
        if (!planet.alien() || !c.id.equals(planet.town.lord)) {
            return false;
        }
        planet.town.lord = null; // (their unrest stays: letting them go for a moment doesn't calm anyone)
        planet.town.alone = this.galaxy.level().getGameTime() + Town.ALONE;
        this.galaxy.changed();
        this.galaxy.save(true);
        Galaxy.say(p, "The " + planet.aliens.title + " of " + planet.name + " are free again. They want to be on their own for " + Galaxy.minutes(Town.ALONE), ChatFormatting.YELLOW);
        return true;
    }

    /** Can this alien village join the empire without a fight? Only allies do. Null when it can, else why not. */
    String cantJoin(Civ c, Planet planet) {
        return !planet.alien() ? "Nobody lives there on their own" : c.empire == null ? "You need an empire first: /galaxy empire" : planet.town.lord != null ? c.id.equals(planet.town.lord) ? "They're your vassals already" : "They belong to another empire"
            : this.galaxy.invasionOf(planet) != null ? "Not during an attack" : this.vassalCount(c.id) >= MOST_VASSALS ? "You have " + MOST_VASSALS + " vassals: that's as many as an empire can hold"
            : this.galaxy.aliens.standing(c, planet.aliens).mood() != Standing.Mood.ALLY ? "Only allies join you: become better friends first"
            : planet.town.alone(this.galaxy.level().getGameTime()) > 0 ? "They want to be on their own for " + Galaxy.minutes(planet.town.alone(this.galaxy.level().getGameTime())) + " more" : null;
    }

    boolean join(ServerPlayer p, Civ c, Planet planet) {
        String no = this.cantJoin(c, planet);
        if (no != null) {
            Galaxy.say(p, no, ChatFormatting.RED);
            return false;
        }
        this.take(c, planet);
        return true;
    }

    private void take(Civ c, Planet planet) {
        planet.town.lord = c.id;
        planet.town.unrest = Math.min(planet.town.unrest, Town.UPRISING / 2 - 60); // so it's always said before they rise up
        this.galaxy.changed();
        this.galaxy.save(true);
        this.galaxy.players().forEach(x -> x.sendSystemMessage(Component.literal("The " + planet.aliens.title + " of " + planet.name + " joined ").withStyle(ChatFormatting.GOLD).append(named(c.empire))));
    }

    /** They're losing: offers whoever attacks them to spare them for their loyalty. */
    void offer(Invasion attack) {
        ServerPlayer p = this.galaxy.online(attack.attacker);
        if (p == null || this.of(attack.attacker) == null) {
            return;
        }
        p.sendSystemMessage(Component.literal("The " + attack.planet.aliens.title + " are losing and offer to serve you: end the attack and they're your vassals. They keep " + attack.planet.name + " and pay tribute. ").withStyle(ChatFormatting.YELLOW)
            .append(button("[Accept]", ChatFormatting.GREEN, "/galaxy vassal spare")).append(Component.literal(" Or go on and take it.").withStyle(ChatFormatting.GRAY)));
    }

    /** The attacker takes that offer. */
    boolean spare(ServerPlayer p, Civ c) {
        Invasion attack = this.galaxy.invasions.stream().filter(i -> !i.crack && i.attacker.equals(c.id) && i.planet.alien()).findFirst().orElse(null);
        String no = attack == null ? "You aren't invading any aliens" : c.empire == null ? "You need an empire first: /galaxy empire" : !attack.losing() ? "They don't give in yet: beat all their guards and hold the planet for 2 minutes"
            : this.vassalCount(c.id) >= MOST_VASSALS ? "You have " + MOST_VASSALS + " vassals: that's as many as an empire can hold" : null;
        if (no != null) {
            Galaxy.say(p, no, ChatFormatting.RED);
            return false;
        }
        attack.settle("The " + attack.planet.aliens.title + " gave in to " + this.galaxy.actor(c));
        attack.planet.town.unrest = 0;
        Standing s = this.galaxy.aliens.standing(c, attack.planet.aliens);
        this.galaxy.aliens.change(c, attack.planet.aliens, -s.points, "Peace");
        s.until = 0;
        this.take(c, attack.planet);
        return true;
    }

    // ------------------------------------------------------------------ soldiers

    List<Fighter> soldiers(UUID lord) {
        return Fighter.all().stream().filter(f -> f.galaxy == this.galaxy && f.kind == Fighter.Kind.SOLDIER && f.side.equals(lord)).toList();
    }

    boolean recruit(ServerPlayer p, Civ c) {
        int most = this.mostSoldiers(c.id);
        if (c.empire == null || c.empire.soldiers >= most || !Cost.pay(p, SOLDIER)) {
            Galaxy.say(p, c.empire == null ? "Found an empire first" : c.empire.soldiers >= most ? most >= MOST_SOLDIERS ? "That's as many as an empire can have" : "You can lead " + most + " soldiers now. More planets, vassals and a Citadel make that more"
                : "A soldier costs 6 iron ingots, 2 redstone and 1 gold ingot", ChatFormatting.RED);
            return false;
        }
        c.empire.soldiers++;
        this.galaxy.changed();
        this.galaxy.save(true);
        SubServers.savePlayer(p);
        return true;
    }

    void soldierFell(Fighter f) {
        Civ c = this.galaxy.civ(f.side);
        if (c == null || c.empire == null) {
            return;
        }
        c.empire.soldiers = Math.max(0, c.empire.soldiers - 1);
        this.galaxy.changed();
        ServerPlayer p = this.galaxy.online(c.id);
        if (p != null) {
            p.sendOverlayMessage(Component.literal("You lost a soldier on " + f.planet.name + ": " + c.empire.soldiers + " left").withStyle(ChatFormatting.RED));
        }
    }

    void order(ServerPlayer p, Civ c, Empire.Order order) {
        c.empire.order = order;
        this.galaxy.changed();
        p.sendOverlayMessage(Component.literal("Soldiers: " + order.title.toLowerCase(java.util.Locale.ROOT)).withStyle(ChatFormatting.GREEN));
        this.post(c, this.galaxy.online(c.id));
    }

    /** Where this empire's soldiers should be right now, and puts them there. Only where someone is to see them. */
    private void post(Civ c, ServerPlayer lord) {
        record Duty(Planet planet, boolean follows, Vec3 post, int count) {
        }
        List<Duty> duties = new ArrayList<>();
        ServerLevel level = this.galaxy.level();
        int left = Fighter.peaceful(level) ? 0 : Math.min(c.empire.soldiers, MOST_SOLDIERS);
        Planet here = lord == null ? null : this.galaxy.planetAt(lord.position());
        if (c.empire.order == Empire.Order.FOLLOW && here != null && !Vanish.is(lord) && lord.isAlive() && !lord.isSpectator() && Rig.under(lord) == null && (!this.galaxy.shielded(here) || this.galaxy.welcome(here, lord))) {
            int n = Math.min(left, ALONG);
            duties.add(new Duty(here, true, lord.position(), n));
            left -= n;
        }
        for (Invasion i : this.galaxy.invasions) {
            if (c.empire.order == Empire.Order.INVADE && !i.crack && i.attacker.equals(c.id) && level.isPositionEntityTicking(net.minecraft.core.BlockPos.containing(i.where()))) {
                int n = Math.min(left, ALONG);
                duties.add(new Duty(i.planet, false, i.where(), n));
                left -= n;
            }
        }
        for (Planet p : this.realm(c.id)) {
            if (left <= 0 || p.resetting() || duties.stream().anyMatch(d -> d.planet == p) || this.galaxy.players().stream().noneMatch(x -> p.contains(x.position()))) {
                continue;
            }
            Invasion attack = this.galaxy.invasionOf(p);
            int n = Math.min(left, GARRISON);
            duties.add(new Duty(p, false, attack != null && !attack.crack ? attack.where() : p.citadel != null ? Vec3.atBottomCenterOf(p.citadel) : Vec3.atBottomCenterOf(p.spawn()), n));
            left -= n;
        }
        List<Fighter> all = new ArrayList<>(this.soldiers(c.id));
        for (Duty d : duties) {
            int have = 0;
            for (Fighter f : List.copyOf(all)) {
                if (f.planet == d.planet && f.follows == d.follows && have < d.count) {
                    f.post = d.post;
                    all.remove(f);
                    have++;
                }
            }
            for (; have < d.count; have++) {
                Vec3 at = Fighter.near(level, d.post, 2, 6);
                if (at == null) {
                    break;
                }
                Fighter f = Fighter.soldier(this.galaxy, d.planet, c, at, d.post);
                f.follows = d.follows;
            }
        }
        all.forEach(Fighter::leave);
    }

    // ------------------------------------------------------------------ tribute and unrest

    /** What one tribute brings from everyone together, by item id. */
    Map<String, Integer> tribute(UUID lord) {
        Map<String, Integer> out = new java.util.LinkedHashMap<>();
        int aliens = this.subjects(lord).size();
        int bonus = this.citadel(lord) ? 3 : 2;
        if (aliens > 0) {
            out.put("emerald", aliens * bonus);
            out.put("iron_ingot", aliens * bonus * 2);
        }
        return out;
    }

    /** Hands over what waits for them. */
    boolean collect(ServerPlayer p, Civ c) {
        if (c.empire == null || c.empire.treasury.isEmpty()) {
            return false;
        }
        Map<String, Integer> all = Map.copyOf(c.empire.treasury);
        c.empire.treasury.clear();
        all.forEach((item, n) -> Gear.give(p, new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(item)), n)));
        this.galaxy.changed();
        this.galaxy.save(true);
        SubServers.savePlayer(p);
        return true;
    }

    void tick(int now) {
        if (now % 20 != 0) {
            return;
        }
        if (now % 1200 == 0) {
            this.galaxy.changed(); // how long everyone played for their tribute: a crash loses a minute at most
        }
        for (Civ c : List.copyOf(this.galaxy.civs())) {
            ServerPlayer p = this.galaxy.online(c.id);
            boolean plays = p != null && !p.isSpectator() && !SubServers.waitsForLobby(p) && !c.startOver;
            if (plays && c.lord != null) {
                this.serves(p, c);
            }
            if (plays && this.galaxy.aliens.on) {
                this.unrest(p, c);
            } else { // it goes on when they're back
                this.galaxy.planets().stream().filter(x -> x.town != null && x.town.uprising > 0 && c.id.equals(x.owner)).forEach(x -> this.rebels(x).forEach(Fighter::leave));
            }
            if (c.empire != null) {
                if (plays && (c.empire.since += 20) >= TRIBUTE_EVERY) {
                    c.empire.since = 0;
                    this.pay(c, this.tribute(c.id));
                }
                this.post(c, plays ? p : null);
            }
        }
    }

    private void pay(Civ lord, Map<String, Integer> what) {
        if (what.isEmpty()) {
            return;
        }
        what.forEach(lord.empire::bring);
        this.galaxy.changed();
        ServerPlayer p = this.galaxy.online(lord.id);
        if (p != null) {
            Galaxy.say(p, "Tribute arrived. Collect it in /galaxy empire", ChatFormatting.GREEN);
        }
    }

    /** A second of a vassal's playing. */
    private void serves(ServerPlayer p, Civ c) {
        Civ lord = this.galaxy.civ(c.lord);
        if (lord == null || lord.empire == null) {
            this.free(c, "Your lord's empire is gone");
            return;
        }
        if (c.sworn > 0) {
            c.sworn = Math.max(0, c.sworn - 20);
            if (c.sworn == 0) {
                Galaxy.say(p, "You can break free from " + lord.empire.name + " now: /galaxy vassal leave", ChatFormatting.YELLOW);
            }
        }
        c.served += 20;
        if (c.served >= TRIBUTE_EVERY) {
            c.served = 0;
            this.pay(lord, Map.of("iron_ingot", 6, "gold_ingot", 1)); // made for the time they played: nothing of theirs is taken
            this.galaxy.changed();
        }
    }

    /** Aliens who are ruled get restless while their ruler plays and nothing keeps order. */
    private void unrest(ServerPlayer p, Civ c) {
        boolean citadel = this.citadel(c.id);
        boolean guarded = c.empire != null && c.empire.order == Empire.Order.GUARD && c.empire.soldiers >= 4;
        for (Planet planet : this.subjects(c.id)) {
            Town town = planet.town;
            if (town.uprising > 0) {
                this.uprising(p, c, planet);
                continue;
            }
            int before = town.unrest;
            town.unrest = Math.clamp(town.unrest + (citadel ? -2 : guarded ? 0 : 1), 0, Town.UPRISING);
            if (town.unrest / 60 != before / 60) {
                this.galaxy.changed();
            }
            if (before < Town.UPRISING / 2 && town.unrest >= Town.UPRISING / 2) {
                Galaxy.say(p, "The " + planet.aliens.title + " of " + planet.name + " are restless. A Citadel, or 4 soldiers who guard your planets, keeps order. Else they rise up in about " + (Town.UPRISING - town.unrest) / 60 + " minutes", ChatFormatting.RED);
            }
            if (town.unrest >= Town.UPRISING) {
                this.rise(p, c, planet);
            }
        }
    }

    void rise(ServerPlayer p, Civ c, Planet planet) {
        Town town = planet.town;
        if (planet.owner == null) {
            town.lord = null;
            town.unrest = 0;
            town.alone = this.galaxy.level().getGameTime() + Town.ALONE;
            this.galaxy.changed();
            this.galaxy.aliens.change(c, planet.aliens, -25, "Uprising");
            this.galaxy.announce("The " + planet.aliens.title + " of " + planet.name + " broke free from " + this.galaxy.actor(c) + "!", ChatFormatting.GOLD);
            return;
        }
        town.uprising = UPRISING_LASTS;
        town.rebels = Town.REBELS;
        this.galaxy.changed();
        Galaxy.title(p, "Uprising", "The " + planet.aliens.title + " of " + planet.name + " want to be free", ChatFormatting.RED);
        Galaxy.say(p, "Uprising on " + planet.name + "! Go there and beat its " + Town.REBELS + " rebels within " + Galaxy.minutes(UPRISING_LASTS) + " of playing, or the planet is theirs again", ChatFormatting.RED);
    }

    private void uprising(ServerPlayer p, Civ c, Planet planet) {
        Town town = planet.town;
        town.uprising = Math.max(0, town.uprising - 20);
        List<Fighter> rebels = this.rebels(planet);
        if (this.galaxy.planetAt(p.position()) == planet && !Vanish.is(p) && !Fighter.peaceful(this.galaxy.level())) {
            for (int i = rebels.size(); i < town.rebels; i++) {
                Vec3 at = Fighter.near(this.galaxy.level(), p.position(), 9, 18);
                if (at != null) {
                    Fighter.alien(this.galaxy, Fighter.Kind.RAIDER, planet, planet.aliens, c.id, at, p.position()).leash = 60;
                }
            }
            rebels.forEach(f -> f.post = p.position());
        } else {
            rebels.forEach(Fighter::leave);
        }
        if (town.uprising % 1200 == 0) {
            this.galaxy.changed();
        }
        if (town.uprising > 0) {
            return;
        }
        this.rebelsLeave(planet);
        town.unrest = Town.UPRISING / 2;
        if (c.home == planet.id || this.galaxy.ownedBy(c.id).size() < 2 || Fighter.peaceful(this.galaxy.level())) {
            Galaxy.say(p, "The uprising on " + planet.name + " is over: they stay with you for now", ChatFormatting.YELLOW);
            this.galaxy.changed();
            return;
        }
        planet.owner = null;
        this.galaxy.aliens.changedHands(planet);
        this.galaxy.nuclear.changedHands(planet.id);
        this.galaxy.changed();
        this.galaxy.save(true);
        this.galaxy.aliens.change(c, planet.aliens, -25, "Uprising");
        this.galaxy.announce("The " + planet.aliens.title + " took " + planet.name + " back from " + this.galaxy.actor(c) + "!", ChatFormatting.GOLD);
    }

    private List<Fighter> rebels(Planet planet) {
        return planet.owner == null ? List.of() : Fighter.on(planet).stream().filter(f -> f.kind == Fighter.Kind.RAIDER && f.people == planet.aliens && f.side.equals(planet.owner)).toList();
    }

    void rebelsLeave(Planet planet) {
        this.rebels(planet).forEach(Fighter::leave);
        planet.town.rebels = 0;
    }

    /** One of the rebels is beaten. */
    void rebelFell(Fighter f) {
        Planet planet = f.planet;
        if (planet.aliens != f.people || planet.town.uprising <= 0 || !f.side.equals(planet.owner)) {
            return;
        }
        planet.town.rebels--;
        this.galaxy.changed();
        if (planet.town.rebels <= 0) {
            planet.town.uprising = 0;
            planet.town.unrest = 0;
            ServerPlayer p = this.galaxy.online(f.side);
            if (p != null) {
                Galaxy.title(p, "Uprising over", planet.name + " stays yours", ChatFormatting.GREEN);
            }
        }
    }
}
