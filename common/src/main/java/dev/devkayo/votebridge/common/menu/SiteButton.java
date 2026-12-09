package dev.devkayo.votebridge.common.menu;

import java.util.List;

/**
 * One vote site. {@code site} is the service name the site sends with its votes,
 * {@code link} may be empty to take the matching entry from vote-links.
 */
public record SiteButton(String id, int slot, ItemLook look, String site, String link, int cooldownHours,
        List<String> loreReady, List<String> loreWaiting, List<String> message) {

    public SiteButton {
        loreReady = List.copyOf(loreReady);
        loreWaiting = List.copyOf(loreWaiting);
        message = List.copyOf(message);
    }
}
