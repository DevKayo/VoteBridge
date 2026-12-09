package dev.devkayo.votebridge.common;

/**
 * What the plugin needs from the server or proxy it runs on. Implementations must
 * be thread safe; game state is only touched through {@link #sync(Runnable)}.
 */
public interface Platform {

    void runConsoleCommand(String command);

    void sendMessage(String player, String message);

    void broadcast(String message);

    void playSound(String player, String sound);

    boolean isOnline(String player);

    /** False for offline players and on platforms without permissions. */
    default boolean hasPermission(String player, String permission) {
        return false;
    }

    /** Title and subtitle in the middle of the screen; ignored where the platform cannot show them. */
    default void sendTitle(String player, String title, String subtitle) {
    }

    default void sendActionBar(String player, String text) {
    }

    /** Runs on the thread that may call the server API. */
    void sync(Runnable task);

    void async(Runnable task);

    /** Repeats {@code task} off the main thread; returns a handle that cancels it. */
    Cancellable repeatAsync(Runnable task, long delaySeconds, long periodSeconds);

    void info(String message);

    void warn(String message, Throwable error);

    default void warn(String message) {
        warn(message, null);
    }

    interface Cancellable {
        void cancel();
    }
}
