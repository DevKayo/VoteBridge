package dev.devkayo.votebridge.common.site;

import java.io.IOException;
import java.util.List;

public interface VoteApi {

    /** Votes of the last 24 hours that have not been rewarded yet, oldest first. */
    List<RemoteVote> unclaimedVotes() throws IOException;

    /** Marks the open votes of one player as rewarded and returns how many there were. */
    int claim(String username) throws IOException;
}
