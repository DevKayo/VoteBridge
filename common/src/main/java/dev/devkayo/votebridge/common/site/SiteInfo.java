package dev.devkayo.votebridge.common.site;

public record SiteInfo(
        String name,
        String slug,
        String url,
        Integer rank,
        int votesMonth,
        int votesTotal,
        boolean online,
        int playersOnline,
        int playersMax) {
}
