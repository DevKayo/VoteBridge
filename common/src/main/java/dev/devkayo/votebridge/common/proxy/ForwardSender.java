package dev.devkayo.votebridge.common.proxy;

/** Sends a signed vote to the backend server a player is currently on. */
public interface ForwardSender {

    /** @return false when the player is not connected to a backend server */
    boolean send(String player, String channel, byte[] payload);
}
