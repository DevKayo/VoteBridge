package dev.devkayo.votebridge.server;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import dev.devkayo.votebridge.common.Platform;

final class TestPlatform implements Platform {

    final List<String> commands = new ArrayList<>();
    final List<String> messages = new ArrayList<>();
    final List<String> notes = new ArrayList<>();
    final Set<String> online = new HashSet<>();

    @Override
    public void runConsoleCommand(String command) {
        commands.add(command);
    }

    @Override
    public void sendMessage(String player, String message) {
        messages.add(player + ": " + message);
    }

    @Override
    public void broadcast(String message) {
    }

    @Override
    public void playSound(String player, String sound) {
    }

    @Override
    public boolean isOnline(String player) {
        return online.contains(player);
    }

    @Override
    public void sync(Runnable task) {
        task.run();
    }

    @Override
    public void async(Runnable task) {
        task.run();
    }

    @Override
    public Cancellable repeatAsync(Runnable task, long delaySeconds, long periodSeconds) {
        return () -> {
        };
    }

    @Override
    public void info(String message) {
        notes.add(message);
    }

    @Override
    public void warn(String message, Throwable error) {
        notes.add(message);
    }
}
