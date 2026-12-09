package dev.devkayo.votebridge.common.reward;

import dev.devkayo.votebridge.common.Platform;

public final class PlatformDispatcher implements Dispatcher {

    private final Platform platform;

    public PlatformDispatcher(Platform platform) {
        this.platform = platform;
    }

    @Override
    public void dispatch(RewardAction action) {
        platform.sync(() -> {
            for (String command : action.commands()) {
                try {
                    platform.runConsoleCommand(command);
                } catch (RuntimeException error) {
                    platform.warn("A reward command failed and was skipped: " + command + ". Run it in the console"
                            + " to see why; the rest of the reward was still handed out.", error);
                }
            }
            if (!action.message().isEmpty()) {
                platform.sendMessage(action.player(), action.message());
            }
            if (!action.broadcast().isEmpty()) {
                platform.broadcast(action.broadcast());
            }
            if (!action.title().isEmpty() || !action.subtitle().isEmpty()) {
                platform.sendTitle(action.player(), action.title(), action.subtitle());
            }
            if (!action.actionbar().isEmpty()) {
                platform.sendActionBar(action.player(), action.actionbar());
            }
            if (!action.sound().isEmpty()) {
                try {
                    platform.playSound(action.player(), action.sound());
                } catch (RuntimeException error) {
                    platform.warn("The sound \"" + action.sound() + "\" does not exist on this server version, so"
                            + " it was not played. Check the sound name in the reward.", error);
                }
            }
        });
    }
}
