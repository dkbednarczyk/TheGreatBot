package xyz.bednarczyk.thegreatbot;

import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ActivationState extends SavedData {
    private static final Logger LOGGER = LoggerFactory.getLogger("TheGreatBot-State");

    private static final Codec<UUID> UUID_CODEC = Codec.STRING.xmap(UUID::fromString, UUID::toString);

    private static final Codec<ActivationState> CODEC = UUID_CODEC.listOf()
        .xmap(ActivationState::new, ActivationState::getActivatedPlayers);

    private static final SavedDataType<ActivationState> type = new SavedDataType<>(
        Identifier.withDefaultNamespace(TheGreatBot.MOD_ID),
        ActivationState::new,
        CODEC,
        DataFixTypes.LEVEL
    );

    private final Set<UUID> activatedPlayersSet;

    private ActivationState() {
        activatedPlayersSet = new HashSet<>();
    }

    private ActivationState(List<UUID> activatedPlayers) {
        this.activatedPlayersSet = new HashSet<>(activatedPlayers);
    }

    public static ActivationState getServerState(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(type);
    }

    private List<UUID> getActivatedPlayers() {
        return new ArrayList<>(activatedPlayersSet);
    }

    public boolean isActivated(UUID playerUUID) {
        return activatedPlayersSet.contains(playerUUID);
    }

    public void activatePlayer(UUID playerUUID, String playerName) {
        if (!activatedPlayersSet.add(playerUUID)) {
            LOGGER.info("Player {} is already activated.", playerName);
            return;
        }

        setDirty();
        LOGGER.info("Player {} (UUID: {}) has been added to activated players.", playerName, playerUUID);
    }
}
