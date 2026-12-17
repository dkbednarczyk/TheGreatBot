package xyz.bednarczyk.thegreatbot;

import java.util.function.Supplier;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ActivationListener extends ListenerAdapter {
    private static final Logger LOGGER = LoggerFactory.getLogger("TheGreatBot-Discord");

    private final Config config;
    private final ActivationService activationService;
    private final Supplier<MinecraftServer> serverSupplier;

    public ActivationListener(Config config, ActivationService activationService, Supplier<MinecraftServer> serverSupplier) {
        this.config = config;
        this.activationService = activationService;
        this.serverSupplier = serverSupplier;
    }

    @Override
    public void onMessageReceived(MessageReceivedEvent event) {
        if (event.getAuthor().isBot() || !event.isFromGuild()) {
            return;
        }

        var channel = event.getChannel();
        if (!channel.getId().equals(config.verificationsChannelId)) {
            return;
        }

        // Validate that the code is exactly 6 digits
        String code = event.getMessage().getContentRaw().trim();
        if (!code.matches("\\d{6}")) {
            return;
        }

        MinecraftServer server = serverSupplier.get();
        if (server == null) {
            LOGGER.error("Cannot process activation code {}, server instance is null", code);
            channel.sendMessage("Minecraft server is not available right now. Try again later.").queue();
            return;
        }

        String approverTag = event.getAuthor().getAsTag();
        String approverMention = event.getAuthor().getAsMention();
        var guild = event.getGuild();

        server.execute(() -> {
            ActivationService.ApprovalResult result = activationService.approveActivation(code);

            if (result.status() == ActivationService.Status.INVALID) {
                channel.sendMessage("❌ Invalid or expired activation code.").queue();
                LOGGER.warn("Invalid activation code attempt: {} by user {}", code, approverTag);
                return;
            }

            if (result.status() == ActivationService.Status.EXPIRED) {
                channel.sendMessage("❌ This activation code has expired.").queue();
                LOGGER.warn("Expired activation code attempt: {} by user {}", code, approverTag);
                return;
            }

            Activation activation = result.activation();
            String playerName = activation.getPlayerName();
            ActivationState.getServerState(server).activatePlayer(activation.getPlayerUUID(), playerName);

            channel.sendMessage("Player **%s** has been activated!".formatted(playerName)).queue();
            LOGGER.info("Player {} activated by Discord user {}", playerName, approverTag);

            TextChannel tracking = guild.getChannelById(TextChannel.class, config.trackingChannelId);
            if (tracking != null) {
                tracking.sendMessage("Player **%s** has been activated by %s.".formatted(playerName, approverMention)).queue();
            } else {
                LOGGER.error("Tracking channel ID not found: {}", config.trackingChannelId);
            }
        });
    }
}
