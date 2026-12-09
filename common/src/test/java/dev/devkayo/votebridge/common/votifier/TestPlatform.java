package dev.devkayo.votebridge.common.votifier;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import dev.devkayo.votebridge.common.Platform;

// Thread safe, since the listener logs from its socket threads.
final class TestPlatform implements Platform {

    private final List<String> notes = new CopyOnWriteArrayList<>();

    List<String> notes() {
        return Collections.unmodifiableList(notes);
    }

    boolean noted(String fragment) {
        return notes.stream().anyMatch(note -> note.contains(fragment));
    }

    @Override
    public void runConsoleCommand(String command) {
    }

    @Override
    public void sendMessage(String player, String message) {
    }

    @Override
    public void broadcast(String message) {
    }

    @Override
    public void playSound(String player, String sound) {
    }

    @Override
    public boolean isOnline(String player) {
        return false;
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
