package dev.devkayo.votebridge.common;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class FakePlatform implements Platform {

    final List<String> commands = new ArrayList<>();
    final List<String> messages = new ArrayList<>();
    final List<String> broadcasts = new ArrayList<>();
    final List<String> sounds = new ArrayList<>();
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
        broadcasts.add(message);
    }

    @Override
    public void playSound(String player, String sound) {
        sounds.add(player + ": " + sound);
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
