package dev.devkayo.votebridge.common.menu;

import java.util.List;

/** What a click on a menu slot does. Texts are already coloured and filled in. */
public sealed interface MenuAction {

    MenuAction NONE = new Nothing();

    record Nothing() implements MenuAction {
    }

    /** Closes the menu and sends the lines; the lines marked as link open {@code url} on click. */
    record OpenLink(String url, String hover, List<ChatLine> lines) implements MenuAction {
        public OpenLink {
            lines = List.copyOf(lines);
        }
    }

    /** Closes the menu and sends one message. */
    record Notice(String message) implements MenuAction {
    }

    record Claim() implements MenuAction {
    }

    record Close() implements MenuAction {
    }

    record RunCommands(boolean console, List<String> commands, boolean close) implements MenuAction {
        public RunCommands {
            commands = List.copyOf(commands);
        }
    }

    record ChatLine(String text, boolean link) {
    }
}
