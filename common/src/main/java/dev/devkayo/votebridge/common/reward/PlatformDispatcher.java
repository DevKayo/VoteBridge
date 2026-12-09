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
                    platform.warn("Reward command failed: " + command, error);
                }
            }
            if (!action.message().isEmpty()) {
                platform.sendMessage(action.player(), action.message());
            }
            if (!action.broadcast().isEmpty()) {
                platform.broadcast(action.broadcast());
            }
            if (!action.sound().isEmpty()) {
                try {
                    platform.playSound(action.player(), action.sound());
                } catch (RuntimeException error) {
                    platform.warn("Unknown sound: " + action.sound(), error);
                }
            }
        });
    }
}
