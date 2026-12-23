<p align="center"><img src="assets/banner.png" alt="VoteBridge" width="100%"></p>

<p align="center">
  <a href="https://github.com/DevKayo/VoteBridge/releases/latest"><img src="https://img.shields.io/github/v/release/DevKayo/VoteBridge" alt="Latest release"></a>
  <a href="https://github.com/DevKayo/VoteBridge/releases"><img src="https://img.shields.io/github/downloads/DevKayo/VoteBridge/total" alt="Downloads"></a>
  <a href="https://github.com/DevKayo/VoteBridge/actions/workflows/build.yml"><img src="https://github.com/DevKayo/VoteBridge/actions/workflows/build.yml/badge.svg?branch=main" alt="Build status"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue.svg" alt="License: MIT"></a>
  <img src="https://img.shields.io/badge/Java-17%2B-orange.svg" alt="Java 17+">
</p>

# VoteBridge

A vote reward plugin for Spigot, Paper, Velocity and BungeeCord. It speaks the
Votifier protocol itself and works with every vote site that sends Votifier
votes. A single server needs one jar, a proxy network needs the proxy jar and
the server jar.

If your server is listed on [MinecraftVote.net](https://minecraftvote.net), a
plugin key additionally fills in your vote link and recovers votes cast while
your server was offline. Without a key the plugin sends nothing anywhere.

## Features

- Built-in Votifier listener, protocol v1 (RSA) and v2 (HMAC-SHA256). NuVotifier
  is not needed, but an existing NuVotifier install keeps working (except on
  Velocity).
- An admin window: `/vb` opens a menu in the game with a setup check, the reward,
  your vote link, the MinecraftVote.net key, the details for your vote sites,
  a test vote and switches for announcements and reminders. It writes
  `config.yml` for you and speaks German to German game clients. No file
  editing needed for the first setup.
- A vote menu: `/vote` opens a clean three row chest menu with one button per
  vote site and its cooldown, the player's stats and a claim button. Set up in
  `menu.yml`, or turned off for plain chat links.
- Rewards per vote: console commands, a private message, a broadcast, a sound,
  a title, a subtitle and an action bar line.
- Extras with a chance (`0.25` or `"25%"`) and a weighted `random` pool, one
  pick per vote.
- Different rewards per vote site, in the same config file.
- Bonus rewards for players with a permission, for example
  `votebridge.bonus.vip`.
- Milestones, counted per calendar month or over all time.
- Streaks for voting several days in a row.
- A vote party with a shared counter.
- Reminders for players who have not voted for a while, with clickable links.
- A broadcast cooldown, so a player voting on five sites is announced once.
- Offline queue with a per-player cap, handed out on join or with `/vote claim`.
- Proxy support: take votes in on the proxy and pay out on the backend the
  player is on, over a signed plugin message channel. The proxy counts every
  vote, so totals, milestones, streaks and the vote party are the same on
  every backend.
- PlaceholderAPI placeholders.
- Everything applies with `/vb reload`. Nothing needs a restart.

## Requirements

- Java 17 or newer
- Bukkit, Spigot, Paper or Folia 1.20 or newer (`api-version: 1.20`)
- Or Velocity / BungeeCord for the proxy jar
- The Votifier port (default `8192`) reachable from the internet
- Optional: PlaceholderAPI (server jar), NuVotifier if you already run it

Each release has two jars:

| Jar | Platform |
|---|---|
| `votebridge-server-<version>.jar` | Bukkit, Spigot, Paper, Folia |
| `votebridge-proxy-<version>.jar` | Velocity, BungeeCord |

Download them from the [releases page](https://github.com/DevKayo/VoteBridge/releases).

## Installation

### Single server

You need one jar: `votebridge-server-<version>.jar`.

1. Put the server jar into `plugins/` and start the server once. The plugin
   writes `plugins/VoteBridge/config.yml`, `menu.yml` for the vote menu, an
   RSA keypair in `plugins/VoteBridge/rsa/` and a Votifier v2 token into the
   config.
2. Open port `8192` (TCP) in your firewall and at your host. Vote sites connect
   to your server, not the other way round.
3. In each vote site's settings for your listing, enter your address, the port,
   and either `votifier.token` from the config (Votifier 2) or the contents of
   `rsa/public.key` (Votifier 1).
4. Type `/vb` in the game as an operator. The admin window sets up the reward,
   your vote link and the MinecraftVote.net key and sends a test vote, without
   editing any file. Prefer the file? Fill in `vote-links` and `rewards`, then
   run `/vb reload` and `/vb test <yourname>`.

On Velocity the data folder is `plugins/votebridge/`, in lower case.

### Proxy network

You need **both jars**:

| Jar | Goes on | What it does |
|---|---|---|
| `votebridge-proxy-<version>.jar` | the proxy (Velocity or BungeeCord) | takes the votes in and passes them on |
| `votebridge-server-<version>.jar` | every backend server players can be on, the lobby included | hands out the rewards and has the `/vote` menu and the `/vb` admin window |

The admin window and the vote menu are part of the server jar, so you see them
on a backend, not on the proxy. Use the same VoteBridge version everywhere.

1. Put the proxy jar on the proxy and the server jar on every backend.
2. Start everything once.
3. Run `/vb proxysecret` on the proxy console and paste the value into
   `proxy.secret` on every backend. Then `/vb reload` on each backend.
4. Set `votifier.mode: "OFF"` on the backends and point the vote sites at the
   proxy.
5. Set up the rewards and vote links on a backend with `/vb` (the admin window)
   or in its `config.yml`.

Never install both jars on the same server or proxy, and put `site.key`
in one config only (on a network, the proxy's). The same key in two places makes
both poll and pays every vote twice. Rewards, milestones, streaks and the vote
party are set up on the backends. See [SETUP.md](docs/SETUP.md#a-proxy-network)
for details.

## Configuration

A minimal reward setup:

```yaml
vote-links:
  - "https://minecraftvote.net/vote/your-server"

rewards:
  default:
    commands:
      - "give {player} diamond 2"
    message: "{prefix}&aThanks for voting on &f{site}&a."
    broadcast: "{prefix}&f{player} &7voted. &f/vote"
    sound: "ENTITY_PLAYER_LEVELUP"
  sites:
    "minecraftvote.net":
      commands:
        - "give {player} diamond 3"

site:
  key: ""   # optional, from your MinecraftVote.net dashboard
```

Commands run as console. `rewards.sites` is keyed by the service name the vote
site sends. A listed site replaces `rewards.default` for its votes, it is not
merged; anything not listed gets the default.

`config.yml` also holds `permission-bonus`, `milestones`, `streaks`,
`vote-party`, `broadcasts`, `reminder` and all messages. The vote menu has its
own file, `menu.yml`: buttons, slots, materials and texts. Set `enabled: false`
there to print chat links instead. The full reference, with recipes for money,
crate keys, ranks and vote parties, is in [CONFIG.md](docs/CONFIG.md).

## Commands and permissions

| Command | Permission | Description |
|---|---|---|
| `/vote` | `votebridge.use` | Opens the vote menu. Prints the links from `vote-links` when the menu is off and from the console. |
| `/vote links` | `votebridge.use` | Prints the links from `vote-links` as clickable chat links. |
| `/vote claim` | `votebridge.use` | Hands out rewards waiting in the offline queue. |
| `/vb` | `votebridge.admin` | Opens the admin window (players only). On a proxy it lists the commands. |
| `/vb status` | `votebridge.admin` | Proxy only. Shows how votes arrive, what is set up and how many votes wait. |
| `/vb reload` | `votebridge.admin` | Reloads the config, re-runs the MinecraftVote.net lookup and retries the Votifier bind. |
| `/vb votifier` | `votebridge.admin` | Shows the intake mode, the bound address, the public key path and whether the token is set. |
| `/vb test <player> [site]` | `votebridge.admin` | Runs the reward path as if a vote had arrived. Without a site it uses `rewards.default`. Counts like a real vote. |
| `/vb proxysecret` | `votebridge.admin` | Console only. Prints this installation's `proxy.secret`. |

`votebridge.use` is granted to everyone, `votebridge.admin` to operators.
Players with `votebridge.use` also get the vote reminders.
On a network with `execute: SERVER`, the proxy leaves `/vote` to the backend
the player is on, so players get the menu there. The proxy jar only registers
its own `/vote` (chat links) while it runs the rewards itself; that one needs no
permission on BungeeCord and on Velocity is only refused where
`votebridge.use` is explicitly set to false.

## Placeholders

In reward commands and messages:

| Placeholder | Value |
|---|---|
| `{prefix}` | `messages.prefix` |
| `{player}` | The voter's name |
| `{site}` | The service name of the vote site |
| `{votes}` | The player's total votes |
| `{votes_month}` | The player's votes this calendar month |
| `{streak}` | Days in a row the player has voted (UTC days) |
| `{count}` | `1` in a normal reward, the step number in a milestone, the number of days in a streak step, the number of rewards in `messages.claimed` |
| `{needed}` | Votes still to go, in `vote-party.broadcast` only |

`{prefix}` is not added automatically; a message has it only where you write it.
An empty message (`""`) is not sent. Colours use `&` codes.

With PlaceholderAPI installed, the server jar registers:

| Placeholder | Value |
|---|---|
| `%votebridge_votes%` | Total votes |
| `%votebridge_votes_month%` | Votes this calendar month |
| `%votebridge_queued%` | Rewards waiting in the offline queue |
| `%votebridge_streak%` | Days in a row the player has voted |
| `%votebridge_top_1_name%`, `%votebridge_top_1_votes%` | Top voters of this month, places 1 to 10 |
| `%votebridge_party_votes%`, `%votebridge_party_needed%`, `%votebridge_party_left%` | Progress of the vote party |

## FAQ

**Do I need NuVotifier?**
No. The plugin speaks Votifier v1 and v2 itself. An existing NuVotifier can
stay on Spigot, Paper and BungeeCord; on Velocity, remove it. See
[SETUP.md](docs/SETUP.md#with-nuvotifier-already-installed).

**Can I turn the menu off?**
Yes. Set `enabled: false` in `menu.yml` and run `/vb reload`. `/vote` then
prints the chat links. `/vote links` prints them either way.

**Do Bedrock players get the menu?**
Yes, players joining through Geyser get a working chest menu. They cannot
click links in chat, so the message after a click shows the address as text.

**How do I give a crate key, money or a rank?**
Put the command your crate, economy or permission plugin uses into
`commands`, with `{player}` for the name. Ready-made blocks are in the
[reward recipes](docs/CONFIG.md#reward-recipes).

**Why are my vote counts different on each server?**
On a network, update the proxy and every backend to 1.2.0 or newer, all to the
same version, with `execute: SERVER`. The proxy then counts every vote and the
backends show its numbers. Older versions counted per backend.

**Does the plugin send data anywhere?**
Only with a `site.key`. It then contacts the site in `site.url` to look up your
listing and to fetch votes cast while your server was down. Without a key it
sends nothing.

**Do I have to restart after changing the config?**
No. `/vb reload` applies `config.yml` and `menu.yml`.

## Keep these private

`votifier.token`, `rsa/private.key`, `site.key` and `proxy.secret` are
credentials. Keep them out of screenshots, pastes and bug reports. Only
`rsa/public.key` is meant to be shared. `/vb proxysecret` prints to the
console, so after running it the secret is also in `latest.log`.

## Building from source

Requires JDK 21+ and Maven. The finished jars run on Java 17+.

```bash
git clone https://github.com/DevKayo/VoteBridge.git
cd VoteBridge
mvn package
```

The jars are written to `server/target/` and `proxy/target/`.

## Documentation

- [Setup](docs/SETUP.md): first install step by step, the vote menu, proxy
  networks, NuVotifier, moving from another vote plugin.
- [Configuration](docs/CONFIG.md): every config key, reward recipes, examples.
- [Troubleshooting](docs/TROUBLESHOOTING.md): sorted by symptom, plus common
  questions.

## Support

Bug reports and questions go to
[GitHub issues](https://github.com/DevKayo/VoteBridge/issues). Include
your server and proxy software with versions, the plugin version, the output of
`/vb votifier` and the relevant console lines. Never post your token,
secret or keys.

Found a security problem? Please do not open a public issue, see
[SECURITY.md](SECURITY.md). Want to change something in the code? See
[CONTRIBUTING.md](CONTRIBUTING.md).

## License

MIT. See [LICENSE](LICENSE).
