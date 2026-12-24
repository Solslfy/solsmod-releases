package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.stone.solsmod.pearl.NpcCommands;
import dev.stone.solsmod.sub.Disguise;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * A name typed in a command (/kill Bob, /tp Bob, /gamemode survival Bob) also finds a disguised player by the name they
 * show, and Pearl Drop NPCs by theirs. A player who's really called that always comes first.
 */
@Mixin(EntitySelector.class)
public abstract class CommandNamesMixin implements NpcCommands.Named {
    @Shadow
    @Final
    private String playerName;

    @Override
    public String solsmod$name() {
        return this.playerName;
    }

    @WrapMethod(method = "findEntities")
    private List<? extends Entity> solsmod$entities(CommandSourceStack source, Operation<List<? extends Entity>> original) throws CommandSyntaxException {
        if (this.playerName == null) {
            return original.call(source);
        }
        List<? extends Entity> found = this.solsmod$called(source);
        found.forEach(NpcCommands::wake);
        return found;
    }

    /** NPCs can share a name: a command for one of them takes the nearest. */
    @WrapMethod(method = "findSingleEntity")
    private Entity solsmod$entity(CommandSourceStack source, Operation<Entity> original) throws CommandSyntaxException {
        if (this.playerName == null) {
            return original.call(source);
        }
        List<? extends Entity> found = this.solsmod$called(source);
        if (found.isEmpty()) {
            throw EntityArgument.NO_ENTITIES_FOUND.create();
        }
        NpcCommands.wake(found.getFirst());
        return found.getFirst();
    }

    @WrapMethod(method = "findPlayers")
    private List<ServerPlayer> solsmod$players(CommandSourceStack source, Operation<List<ServerPlayer>> original) throws CommandSyntaxException {
        if (this.playerName == null) {
            return original.call(source);
        }
        List<? extends Entity> found = this.solsmod$called(source);
        if (found.isEmpty()) {
            return List.of();
        }
        if (found.getFirst() instanceof ServerPlayer player) {
            return List.of(player);
        }
        throw NpcCommands.PLAYERS_ONLY.create(this.playerName);
    }

    @Unique
    private List<? extends Entity> solsmod$called(CommandSourceStack source) {
        ServerPlayer player = Disguise.find(source, this.playerName);
        return player != null ? List.of(player) : NpcCommands.named(source, this.playerName);
    }
}
