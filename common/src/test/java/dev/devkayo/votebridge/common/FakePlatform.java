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
    final Set<String> permissions = new HashSet<>();
    final List<String> titles = new ArrayList<>();
    /** Thrown once by the next {@link #isOnline} call. */
    RuntimeException onlineFailure;
    /** Thrown once by the next {@link #sendMessage} call. */
    RuntimeException messageFailure;
    /** Thrown by {@link #sync}, like a scheduler that refuses tasks while the plugin shuts down. */
    RuntimeException syncFailure;
    /** Drops tasks handed to {@link #sync}, like a server that stops before running them. */
    boolean dropSync;

    @Override
    public void runConsoleCommand(String command) {
        commands.add(command);
    }

    @Override
    public void sendMessage(String player, String message) {
        RuntimeException failure = messageFailure;
        if (failure != null) {
            messageFailure = null;
            throw failure;
        }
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
        RuntimeException failure = onlineFailure;
        if (failure != null) {
            onlineFailure = null;
            throw failure;
        }
        return online.contains(player);
    }

    @Override
    public boolean hasPermission(String player, String permission) {
        return online.contains(player) && permissions.contains(permission);
    }

    @Override
    public void sendTitle(String player, String title, String subtitle) {
        titles.add(player + ": " + title + " / " + subtitle);
    }

    @Override
    public void sendActionBar(String player, String text) {
        titles.add(player + ": bar " + text);
    }

    @Override
    public void sync(Runnable task) {
        if (syncFailure != null) {
            throw syncFailure;
        }
        if (!dropSync) {
            task.run();
        }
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
