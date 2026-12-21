# Setup

A step-by-step guide: a single server first, then the vote menu, then a proxy
network. Every key is described in [CONFIG.md](CONFIG.md); if something does
not work, see [TROUBLESHOOTING.md](TROUBLESHOOTING.md).

Nothing in this plugin needs a restart. `/vb reload` re-reads the config,
re-runs the MinecraftVote.net lookup and retries the Votifier bind.

On Velocity the data folder is `plugins/votebridge/` (lower case). Wherever
these docs say `plugins/VoteBridge/`, use that path on a Velocity proxy.

## Contents

- [What you need](#what-you-need)
- [How a vote travels](#how-a-vote-travels)
- [Single server, step by step](#single-server-step-by-step)
- [The vote menu](#the-vote-menu)
- [A proxy network](#a-proxy-network)
- [With NuVotifier already installed](#with-nuvotifier-already-installed)
- [Moving over from another vote plugin](#moving-over-from-another-vote-plugin)
- [Quick troubleshooting](#quick-troubleshooting)
- [Glossary](#glossary)

## What you need

- Java 17 or newer.
- Bukkit, Spigot, Paper or Folia 1.20 or newer for the server jar.
  Velocity or BungeeCord for the proxy jar.
- One free TCP port that the internet can reach, `8192` by default. If you
  rent your server, you may have to open it in your host's panel.
- Access to the console and to `plugins/VoteBridge/`.
- Your server listed on at least one vote site that sends Votifier votes.

Optional: PlaceholderAPI on the server, and a plugin key if your server is
listed on MinecraftVote.net.

## How a vote travels

1. A player votes for your server on a vote site.
2. The site connects to your server on the Votifier port (`8192` by default).
   If the site cannot reach that port, the plugin never learns about the vote.
3. The plugin checks that the vote really comes from the site (a public key for
   Votifier 1, a token for Votifier 2) and discards it otherwise.
4. The vote carries the site's service name, for example `minecraftvote.net`.
   If `rewards.sites` has an entry for that name it is used, otherwise
   `rewards.default`.
5. If the player is online, the reward runs right away. The vote also counts
   towards the player's totals, milestones, streak and the vote party. If the
   player is offline, the reward waits in the offline queue until their next
   join. The queue is capped per player, so someone returning after a year does
   not run hundreds of commands at once.

### Votes cast while your server was down

Votifier is a push: a vote cast while your server is offline never arrives.
For MinecraftVote.net listings, a plugin key in `site.key` lets the plugin
fetch such votes afterwards, for up to about 24 hours, without paying any vote
twice. Other sites offer no way to do this. Without a key the plugin sends
nothing (see [CONFIG.md](CONFIG.md#site)).

## Single server, step by step

For one server without a proxy. For a network, read this section first, then
[A proxy network](#a-proxy-network).

### 1. Install the jar

Put `votebridge-server-<version>.jar` into `plugins/`. Nothing else is
required.

### 2. Start the server once

The plugin creates:

```
plugins/VoteBridge/
  config.yml
  menu.yml
  rsa/
    public.key
    private.key
```

`config.yml` now contains a generated `votifier.token` and a generated
`proxy.secret` (unused on a single server). `menu.yml` sets up the vote menu.
Vote counts and the offline queue are stored in `votes.yml`, which appears once
there is something to save.

The console shows something like this:

```
[VoteBridge] A votifier token was generated and written to plugins\VoteBridge\config.yml. Copy the value of votifier.token from there into the server settings of your vote site.
[VoteBridge] VoteBridge 1.3.2 is up. Vote intake: the built in listener on 0.0.0.0:8192, public key for older vote sites in plugins\VoteBridge\rsa\public.key.
[VoteBridge] Role: single server, and ready as a backend: forwarded votes are accepted on channel votebridge:votes as soon as proxy.secret here is the same value as on the proxy. The first forwarded vote that arrives says so in this log.
[VoteBridge] Site API: off, because site.key in config.yml is empty. Copy the key from the server settings on minecraftvote.net.
[VoteBridge] Rewards: the default plus 1 vote site, milestones on, vote party off, 1 vote link.
```

The second line tells you where votes come in. The `Role` line only matters
behind a proxy. `Site API: off` is normal until you paste a key. The last line
summarises your config. `/vb votifier` shows the intake status at any time.

The top of `config.yml` has a short "Quick start (3 steps)" that matches the
next steps.

### The easy way: the admin window

Instead of editing `config.yml`, type **`/vb`** in the game (as an operator).
A window opens with everything you need for the first steps: a status check,
the reward (add or remove commands with a click, or type your own into the
chat), your vote link, the MinecraftVote.net key, the details for the vote
sites with a button that copies your token, a test vote and switches for
announcements and reminders. Every change is saved into `config.yml`
(your comments stay) and applied right away. The window speaks German to
German game clients and English to everyone else.

### 3. Open the port

The vote site connects to your server, so port `8192` (TCP) has to be reachable
from the internet:

- open it in the machine's firewall (`ufw allow 8192/tcp`, Windows Firewall or
  your panel);
- if you rent the server, open or forward it in your host's panel as well. Many
  hosts only allow a fixed port range.

If your host gives you a different port, set `votifier.port` to it, run
`/vb reload` and give the vote sites that number.

<a name="5-enter-your-server-at-the-vote-site"></a>

### 4. Enter your server at the vote sites

The vote site decides between Votifier 1 and Votifier 2. Its form asks either
for a token or for a public key. If a site supports both, either works.

| Field | Value |
|---|---|
| Host or IP | The address players connect to |
| Port | `votifier.port`, default `8192` |
| Token (Votifier 2, some forms say "secret") | `votifier.token` from `config.yml` |
| Public key (Votifier 1) | The full contents of `rsa/public.key` |

Paste the public key completely, including line breaks. The public key is not
secret; `private.key` is and never leaves your server. Anyone who has the token
can send your server votes, so treat it like a password.

On MinecraftVote.net, also create a plugin key in your server's dashboard under
the **Plugin & webhook** tab and put it into the config:

```yaml
site:
  key: "the-key-from-the-dashboard"
```

Run `/vb reload`. If the key is accepted, the log says:

```
[VoteBridge] minecraftvote.net: the API key belongs to MyCraft, rank 42 this week, 118 votes this month.
```

A new listing shows `not ranked yet` instead of a rank. A wrong or revoked key
logs a warning instead; Votifier votes keep working regardless.

### 5. Add your vote links

`vote-links` is the list of your vote pages. `/vote links`, the vote menu and
the reminder all take their links from here.

With a MinecraftVote.net key, the lookup from step 4 replaces the example link
with your real vote page (see [CONFIG.md](CONFIG.md#vote-links)). Other vote
sites have no lookup. Add their vote page URLs by hand:

```yaml
vote-links:
  - "https://minecraftvote.net/vote/mycraft"
  - "https://example-list.net/vote/mycraft"
```

### 6. Set your rewards

Edit `rewards.default` in `config.yml`, then run `/vb reload`.

Commands run as console, so player-only commands do nothing; use the console
form, for example `kit vote {player}`. Commands such as `eco give` or
`crates give` come from your economy or crate plugin. If a command works when
you type it into the console, it works here.

Besides commands, a reward can have a message, a broadcast, a sound, a title,
a subtitle, an action bar line, extras with a `chance` and a `random` pool.
Players with a permission can get a `permission-bonus` on top. `milestones`,
`streaks` and `vote-party` add rewards at a number of votes. Ready-made blocks
are in [CONFIG.md](CONFIG.md#reward-recipes).

### 7. Test the reward

```
/vb test YourName
```

This runs the full reward path as if a vote had arrived. Without a site name it
uses `rewards.default`. The console shows:

```
[VoteBridge] Vote for YourName from test: reward handed out.
```

If you are offline, the line ends in `player offline, the reward waits for the
next join` instead. If the reward arrives, your reward config is fine and any
later problem is on the network side. Test votes count towards totals,
milestones, streaks and the vote party, so use a throwaway name on a live
server.

### 8. Check that a real vote arrives

1. Use the site's test button (on MinecraftVote.net, the Votifier tester in the
   dashboard). If it fails, the problem is the port, the host or the
   credentials, not your rewards.
2. Watch the console. Every accepted vote is logged, without `debug`:

   ```
   [VoteBridge] Vote for Notch from minecraftvote.net: reward handed out.
   ```

   The name after `from` is the service name to use under `rewards.sites`.
3. If nothing shows up, set `debug: true` and `/vb reload`. Rejected
   connections are then logged with the reason. Turn it off afterwards.
4. Vote for real while logged in and check that the reward arrives.

## The vote menu

On the server jar, `/vote` opens a chest menu for players. It shows:

- one button per vote site, with a live status per site ("Ready to vote" or
  "Cooldown: 3h 12m"). A click closes the menu and sends a chat message with a
  clickable link;
- the player's stats: total votes, this month, last vote, status, the next
  milestone with a progress bar, the vote party progress and rewards waiting;
- the top voters of the month;
- a claim button, only while rewards wait in the offline queue;
- a close button, and any items you add yourself. Custom items can run a
  command as the player or as the console.

The menu is configured in `plugins/VoteBridge/menu.yml`. The file is written on
the first start, and on existing installs on the first start after updating.
Apply changes with `/vb reload`. A bad value (a wrong material, a slot outside
the menu) is reported in the console with its key and replaced, so `/vote`
keeps working. Every key is in [CONFIG.md](CONFIG.md#menuyml).

Each site button has a `site`: the service name the vote site sends. The
cooldown counts only votes with that name. Without a `link` of its own, the
button uses the entry of `vote-links` whose address matches `site`.

- **Turn it off:** set `enabled: false` in `menu.yml` and run `/vb reload`.
  `/vote` then prints the chat links from `vote-links` again.
- **Chat links:** `/vote links` always prints the clickable links, menu or not.
- **Waiting rewards:** `/vote claim` hands them out, same as the claim button.
- **Console and proxy jar:** these always print the chat links.
- **Bedrock players** (through Geyser) get a working chest menu. They cannot
  click links in chat, so the message after a click shows the address as text.

The menu works on Spigot, Paper and Folia.

On a network with `execute: SERVER`, the proxy leaves `/vote` alone, so it
reaches the backend the player is on and opens the menu there. The proxy only
answers `/vote` itself (with chat links) while it runs the rewards on its own
console: with `execute: PROXY`, or when it has no usable `proxy.secret`.

## A proxy network

On Velocity or BungeeCord, the vote sites send votes to the proxy: it has one
public address and is up whenever the network is. With `execute: SERVER` (the
default) the proxy counts every vote and passes it to the backend the player is
on, which hands out the rewards.

1. Put `votebridge-proxy-<version>.jar` into the proxy's `plugins/`.
2. Put `votebridge-server-<version>.jar` on every backend players can be on,
   including the lobby.
3. Use the same VoteBridge version on the proxy and on every backend. A proxy
   and a backend on different versions do not exchange votes properly; the
   console says which jar to update.
4. Start everything once so all config files exist.
5. On the proxy console, run `/vb proxysecret`. Both jars generate their own
   secret on first start, so a fresh network does not match yet; the proxy's
   value is the one that counts. The command is refused for players in game.
6. Paste that value into `proxy.secret` in every backend's `config.yml`.
7. On every backend, set `votifier.mode: "OFF"` so only the proxy takes votes
   in. Quote `"OFF"`; unquoted, YAML reads it as a boolean.
8. Put `site.key` only into the proxy's config, never on a backend.
9. Open the Votifier port on the proxy and enter the proxy's address, port and
   token (or public key) at the vote sites, as in
   [step 4](#4-enter-your-server-at-the-vote-sites) above.
10. If you use the vote party, set the same `vote-party.votes-needed` on every
    backend.
11. Run `/vb reload` on each backend.

The first forwarded vote a backend accepts is logged once:

```
[VoteBridge] The first vote forwarded by a proxy arrived and was accepted (Steve on minecraftvote.net), so this server and the proxy share the same proxy.secret.
```

To avoid paying a vote twice:

- Only the proxy takes votes in (`votifier.mode: "OFF"` on the backends).
- Let one installation run the rewards: `execute: SERVER` with rewards on the
  backends, or `execute: PROXY` on the proxy.
- `site.key` is in exactly one config, the proxy's. The same key on the proxy
  and a backend makes both poll, and every MinecraftVote.net vote is rewarded
  twice. Neither side can detect this.
- Do not install both jars on the same server.

### What is configured where

With `execute: SERVER`:

| Setting | Where |
|---|---|
| `votifier` (port, token), `site.key` | Proxy |
| `proxy.secret` | Proxy and every backend, same value |
| `votifier.mode: "OFF"` | Every backend |
| `rewards`, `permission-bonus`, `milestones`, `streaks`, `vote-party`, `broadcasts`, `reminder` | Backends |
| `vote-links` | Backends, for the menu, `/vote links` and the reminder. The proxy only uses its own with `execute: PROXY`. |
| `menu.yml` | Backends |

### Choosing `execute`

| Value | Use for |
|---|---|
| `SERVER` (default) | `give`, `eco give`, kits, crates, ranks: anything that lives on a backend |
| `PROXY` | A proxy-side economy or permissions plugin, network-wide broadcasts. No server jar needed on the backends. Rewards on the proxy have no sound, title or action bar. |

### How forwarding works

With `execute: SERVER` the proxy sends the backend the player name, the site,
the time and the player's vote counts, signed with `proxy.secret`. The backend
looks up the reward in its own `config.yml`, so your `rewards`, `milestones`,
`streaks` and `vote-party` sections belong on the backends. The proxy's copies
are used with `execute: PROXY`, or when the proxy has no usable secret and runs
rewards itself. Details on the secret are in [CONFIG.md](CONFIG.md#proxy).

The backend confirms every vote it accepts. If the proxy gets no confirmation
within 90 seconds, the vote goes back into the proxy's queue and is sent again
on the player's next join:

```
[VoteBridge] Vote for Steve from minecraftvote.net: the backend did not confirm it, so it waits on the proxy for the next join.
```

A backend without the jar, with the wrong secret or on another version
therefore delays votes instead of losing them. A second reward is only possible
when a backend paid the vote, its confirmation got lost and the player's next
join is on another backend. Keep the clocks of all machines in sync: a backend
refuses votes that look more than a minute old. Install the jar and
the secret on every backend players can be on, including the lobby.

### Vote counts on a network

With `execute: SERVER`, the proxy counts every vote: the total, this month, the
streak and the vote party. It sends these numbers along with the forwarded
vote. The backends use them for rewards, milestones, streaks and the vote party
instead of counting on their own. So:

- `{votes}`, `%votebridge_votes%` and the menu show the same numbers on every
  backend.
- The vote party starts once per network, on the backend that receives the
  vote that completes it. That is why every backend needs the same
  `vote-party.votes-needed`.
- When a player joins a backend, the proxy sends that player's numbers, the
  time of their last vote per site and the network's top voters there. The
  menu and the placeholders match on every server.
- A vote gets its numbers when it is first handed to a backend. A vote waiting
  for an offline player counts when they join, like on a single server.
- Counts a backend had before the update are kept. The higher of the backend's
  and the proxy's count wins, and the proxy learns it from the backend's
  confirmation.

More in [CONFIG.md](CONFIG.md#vote-counts-on-a-network).

## With NuVotifier already installed

NuVotifier is not needed, but it can stay on Spigot, Paper and BungeeCord.

| `votifier.mode` | What happens |
|---|---|
| `AUTO` (default) | Takes votes from NuVotifier's event if NuVotifier is installed, otherwise binds the port itself. |
| `NUVOTIFIER` | Always takes votes from NuVotifier. |
| `SELF` | Always binds the port itself. Remove NuVotifier or move it to another port. |

With NuVotifier in charge, the vote sites keep NuVotifier's port and
credentials; nothing changes at the sites.

On Velocity, remove NuVotifier. The proxy jar reads NuVotifier only on
BungeeCord and binds the port itself on Velocity.

`/vb votifier` shows which one is active.

## Moving over from another vote plugin

Two plugins handling the same vote pay two rewards. Disable the old plugin's
rewards, or remove it, before the new one receives votes.

- Reward commands: copy them into `rewards.default.commands`, one per line,
  without a leading slash. They run as console here too.
- RSA keys: the plugin uses NuVotifier's base64 format. Copy `public.key` and
  `private.key` from NuVotifier's `rsa` folder into `plugins/VoteBridge/rsa/`
  before the first start, and Votifier 1 sites keep working unchanged.
- Per-site rewards become entries under `rewards.sites`, keyed by service name.
- The port can stay the same, as long as only one plugin binds it.
- NuVotifier itself can stay, see
  [With NuVotifier already installed](#with-nuvotifier-already-installed).

After switching: `/vb test YourName`, the vote site's test button, then one
real vote. Watch the console for a second plugin reacting to the same vote.

## Quick troubleshooting

| Symptom | Check first | More |
|---|---|---|
| No vote ever shows in the console | The port is open at the firewall and the host, and the port at the site matches `/vb votifier` | [No votes arrive at all](TROUBLESHOOTING.md#no-votes-arrive-at-all) |
| The site's test button says the connection failed | Timeout: port. Refused: nothing listens. Rejected: token or public key | [The vote site says the connection failed](TROUBLESHOOTING.md#the-vote-site-says-the-connection-failed) |
| `/vb test` gives nothing | `rewards.default.commands`, and the console after `/vb reload` | [Rewards do not fire even for /vb test](TROUBLESHOOTING.md#rewards-do-not-fire-even-for-vb-test) |
| The vote is logged, but no reward | Player offline, a failing command, or a `rewards.sites` entry | [The console logs the vote but there is no reward](TROUBLESHOOTING.md#the-console-logs-the-vote-but-there-is-no-reward) |
| Rewards fire twice | Two listeners, an old vote plugin, or `site.key` in two configs | [Rewards fire twice](TROUBLESHOOTING.md#rewards-fire-twice) |
| Port already in use at start | NuVotifier or another program on the port | [Port already in use at start](TROUBLESHOOTING.md#port-already-in-use-at-start) |
| Network: the proxy gets the vote, the backend does nothing | Server jar on the backend, same `proxy.secret`, same version | [Rewards work on the proxy but not on the backend](TROUBLESHOOTING.md#rewards-work-on-the-proxy-but-not-on-the-backend) |
| Vote counts differ between backends | Proxy and every backend on the same version, `execute: SERVER` | [Vote counts on a network](#vote-counts-on-a-network) |
| `config.yml` was refused | The key named in the console | [config.yml was refused](TROUBLESHOOTING.md#configyml-was-refused) |

## Glossary

| Term | Meaning |
|---|---|
| Votifier | The protocol vote sites use to notify your server. The site connects to your server on a port you choose. |
| Service name | The name a vote site puts into each vote, for example `minecraftvote.net`. Used as the key under `rewards.sites` and as `site` in `menu.yml`; not necessarily the site's web address. |
| Proxy, backend | The proxy (Velocity, BungeeCord) is what players connect to; backends are the Bukkit, Spigot, Paper or Folia servers behind it. |
| `proxy.secret` | Shared secret that signs votes forwarded from the proxy to a backend. Identical on the proxy and every backend. |
| Milestone | Extra reward at a vote count, per calendar month (`MONTHLY`) or over all time (`TOTAL`). |
| Streak | Votes on several UTC days in a row. Missing a day starts over at 1. |
| Vote party | One counter across all players and sites. Runs its commands once when `votes-needed` is reached, then restarts. |
| Offline queue | Rewards for players who were offline, handed out on join or with `/vote claim`. |
