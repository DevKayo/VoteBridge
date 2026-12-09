package dev.devkayo.votebridge.common.proxy;

/** Sends a signed message to the backend server a player is currently on. */
public interface ForwardSender {

    /** @return false when the player is not connected to a backend server */
    boolean send(String player, String channel, byte[] payload);

    /** Whether the player is on a backend server right now, so a vote can be handed over. */
    boolean connected(String player);
}
