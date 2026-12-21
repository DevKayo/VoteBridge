## VoteBridge 1.3.2

**Update the proxy and all backends together.** Your `config.yml` keeps working. One default
changed to what the docs always said: a `site` section with a key and a `milestones` section
with steps are now on when they have no `enabled` line. Set `enabled: false` to keep one off.

**Fixes: no lost votes**
- A `config.yml` with a mistake no longer costs anyone a reward. Votes and queued rewards
  wait and are handed out once the file is fixed and reloaded.
- Votes that arrive while the server shuts down are kept, also with `offline.queue: false`.
- A vote on its way from the proxy to a backend survives a crash of the proxy. The backend
  confirms a vote only after it is saved.
- `votes.yml` is written so that a power loss cannot leave it empty.
- `/vb test <player> minecraftvote.net` no longer makes the player's next real vote count as
  a repeat.
- A few silent connections can no longer keep vote sites away from the Votifier port.

**Fixes: no double or wrong counts**
- A backend that recovers from a freeze no longer pays a vote another backend already paid.
  An unconfirmed vote now goes back into the proxy's queue after 90 seconds.
- Last month's vote count no longer slips into the new month on a network.
- Votes just before and just after 00:00 UTC count as two votes, and the menu shows
  MinecraftVote.net as ready again from 00:00 UTC.

**Fixes: the `/vb` window**
- It keeps commands you added to `config.yml` by hand but have not reloaded yet.
- It no longer says "saved" when it could not change the file, and it adds the announcement
  and reminder switches to files from before 1.2.0.
- Commands with quotes, such as `tellraw`, can be added and no longer block other changes.
- It names vote sites that have their own reward in `config.yml`. New installs start with one
  reward for every site, so what you set in the window is what every voter gets.
- It shows up to 14 commands, checks the permission on every click, and stops waiting for
  chat input after two minutes.
- The setup check is right with NuVotifier and behind a proxy.
- Open menus close when the plugin is disabled, so nobody can take items out of them.

**Other fixes**
- Saving no longer makes the server stutter with thousands of players.
- Reminders respect `on-join: false` and no longer arrive twice after joining.
- A vote without a broadcast no longer starts the broadcast cooldown.

**New**
- A copy of `votes.yml` per day in `backups/`, the last seven are kept.
- PlaceholderAPI: `%votebridge_top_1_name%`, `%votebridge_top_1_votes%` (places 1 to 10),
  `%votebridge_party_votes%`, `%votebridge_party_needed%`, `%votebridge_party_left%`.
- `/vb status` on the proxy shows how many votes wait and how many are not confirmed yet.
