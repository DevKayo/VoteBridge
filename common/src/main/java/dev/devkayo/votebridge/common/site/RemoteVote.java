package dev.devkayo.votebridge.common.site;

import java.time.Instant;

public record RemoteVote(String id, String username, Instant createdAt, boolean claimed) {
}
