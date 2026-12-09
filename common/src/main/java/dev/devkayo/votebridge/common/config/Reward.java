package dev.devkayo.votebridge.common.config;

import java.util.List;

public record Reward(List<String> commands, String message, String broadcast, String sound) {

    public static final Reward NONE = new Reward(List.of(), "", "", "");

    public Reward {
        commands = List.copyOf(commands);
        message = message == null ? "" : message;
        broadcast = broadcast == null ? "" : broadcast;
        sound = sound == null ? "" : sound;
    }

    public boolean isEmpty() {
        return commands.isEmpty() && message.isEmpty() && broadcast.isEmpty();
    }
}
