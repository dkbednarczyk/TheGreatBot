package xyz.bednarczyk.thegreatbot;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.exceptions.InvalidTokenException;
import net.dv8tion.jda.api.requests.GatewayIntent;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TheGreatBot implements ModInitializer {
    public static final String MOD_ID = "thegreatbot";
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    private static final int RETRY_MINUTES = 3;

    private final ActivationService activationService = new ActivationService();
    private volatile MinecraftServer server;
    private volatile JDA jda; // null until the bot has logged in to Discord
    private ScheduledExecutorService executor; // null if there is no valid config

    @Override
    public void onInitialize() {
        LOGGER.info("Initializing TheGreatBot...");

        Config config = Config.load();
        if (config == null) {
            LOGGER.error("Failed to load The Great Bot config file.");
        } else {
            startBot(config);
        }

        if (jda == null) {
            LOGGER.error("Discord bot is not running. Until it is, only players who are already activated can join.");
        }

        // Always registered, so that players are still checked when the bot is not running.
        registerEvents();

        LOGGER.info("TheGreatBot initialization complete");
    }

    private void startBot(Config config) {
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "TheGreatBot-Scheduler");
            thread.setDaemon(true);
            return thread;
        });

        executor.scheduleAtFixedRate(() -> {
            try {
                int before = activationService.pendingCount();
                activationService.cleanupExpired();

                int removed = before - activationService.pendingCount();
                if (removed > 0) {
                    LOGGER.info("Cleaned up {} expired activation codes", removed);
                }
            } catch (Exception e) {
                LOGGER.error("Error during activation code cleanup", e);
            }
        }, 5, 5, TimeUnit.MINUTES);

        connect(config);
    }

    private void connect(Config config) {
        try {
            jda = JDABuilder
                .createLight(config.botToken, GatewayIntent.MESSAGE_CONTENT, GatewayIntent.GUILD_MESSAGES)
                .addEventListeners(new ActivationListener(config, activationService, () -> server))
                .build();

            LOGGER.info("Discord bot initialized successfully");

            // The server may have stopped while we were connecting.
            if (executor.isShutdown()) {
                jda.shutdown();
            }
        } catch (InvalidTokenException e) {
            LOGGER.error("Discord rejected the bot token. Fix it in the config file and restart the server.");
        } catch (Exception e) {
            if (executor.isShutdown()) {
                return;
            }

            LOGGER.error("Failed to connect to Discord, retrying in {} minutes: {}", RETRY_MINUTES, e.getMessage());
            executor.schedule(() -> connect(config), RETRY_MINUTES, TimeUnit.MINUTES);
        }
    }

    private void registerEvents() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            this.server = server;
            LOGGER.info("Minecraft server starting");
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(_ -> {
            LOGGER.info("Server stopping, shutting down TheGreatBot...");
            this.server = null;
            if (executor != null) {
                executor.shutdownNow();
            }
            if (jda != null) {
                jda.shutdown();
            }
        });

        ServerPlayConnectionEvents.JOIN.register((handler, _, server) -> {
            ServerPlayer player = handler.getPlayer();
            String playerName = player.getName().getString();

            try {
                if (activationService.handlePlayerJoin(server, player, jda != null)) {
                    player.sendSystemMessage(
                        Component.literal("Welcome back, %s!".formatted(playerName)).withStyle(ChatFormatting.GREEN)
                    );
                }
            } catch (Exception e) {
                LOGGER.error("Error handling player join for {}", playerName, e);
                player.connection.disconnect(Component.literal("Failed to check your activation. Please try again."));
            }
        });
    }
}
