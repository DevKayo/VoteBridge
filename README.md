<p align="center"><img src="assets/banner.png" alt="VoteBridge" width="100%"></p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue.svg" alt="License: MIT"></a>
  <img src="https://img.shields.io/badge/Java-17%2B-orange.svg" alt="Java 17+">
</p>

# VoteBridge

A vote reward plugin for Spigot, Paper, Velocity and BungeeCord. It speaks the
Votifier protocol itself, so one jar is the whole installation, and it works
with every vote site that sends Votifier votes.

If your server is listed on [MinecraftVote.net](https://minecraftvote.net), a
plugin key additionally fills in your vote link and recovers votes cast while
your server was offline. Without a key the plugin sends nothing anywhere.

## Features

- Built-in Votifier listener, protocol v1 (RSA) and v2 (HMAC-SHA256). NuVotifier
  is not needed, but an existing NuVotifier install keeps working (except on
  Velocity).
- Rewards per vote: console commands, a private message, a broadcast, a sound.
- Different rewards per vote site, in the same config file.
- Milestones, counted per calendar month or over all time.
- A vote party with a shared counter.
- Offline queue with a per-player cap, handed out on join or with `/vote claim`.
- Proxy support: take votes in on the proxy and pay out on the backend the
  player is on, over a signed plugin message channel.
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

1. Put the server jar into `plugins/` and start the server once. The plugin
   writes `plugins/VoteBridge/config.yml`, an RSA keypair in
   `plugins/VoteBridge/rsa/` and a Votifier v2 token into the config.
2. Open port `8192` (TCP) in your firewall and at your host. Vote sites connect
   to your server, not the other way round.
3. In each vote site's settings for your listing, enter your address, the port,
   and either `votifier.token` from the config (Votifier 2) or the contents of
   `rsa/public.key` (Votifier 1).
4. Set your rewards, then run `/vb reload` and `/vb test <yourname>`.

On Velocity the data folder is `plugins/votebridge/`, in lower case.

### Proxy network

1. Proxy jar on the proxy, server jar on every backend that hands out rewards.
2. Start everything once.
3. Run `/vb proxysecret` on the proxy console and paste the value into
   `proxy.secret` on every backend. Then `/vb reload` on each backend.
4. Set `votifier.mode: "OFF"` on the backends and point the vote sites at the
   proxy.

Do not run both jars on the same server, and put `site.key` in one config only
(on a network, the proxy's). The same key in two places makes both poll and pays
every vote twice. See [SETUP.md](docs/SETUP.md#a-proxy-network) for details.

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
merged; anything not listed gets the default. The full reference, with
recipes for money, crate keys, ranks and vote parties, is in
[CONFIG.md](docs/CONFIG.md).

## Commands and permissions

| Command | Permission | Description |
|---|---|---|
| `/vote` | `votebridge.use` | Shows the links from `vote-links`. |
| `/vote claim` | `votebridge.use` | Hands out rewards waiting in the offline queue. |
| `/vb reload` | `votebridge.admin` | Reloads the config, re-runs the MinecraftVote.net lookup and retries the Votifier bind. |
| `/vb votifier` | `votebridge.admin` | Shows the intake mode, the bound address, the public key path and whether the token is set. |
| `/vb test <player> [site]` | `votebridge.admin` | Runs the reward path as if a vote had arrived. Without a site it uses `rewards.default`. Counts like a real vote. |
| `/vb proxysecret` | `votebridge.admin` | Console only. Prints this installation's `proxy.secret`. |

`votebridge.use` is granted to everyone, `votebridge.admin` to operators.
On the proxy jar, `/vote` needs no permission on BungeeCord; on Velocity it is
only refused where `votebridge.use` is explicitly set to false.

## Placeholders

In reward commands and messages:

| Placeholder | Value |
|---|---|
| `{prefix}` | `messages.prefix` |
| `{player}` | The voter's name |
| `{site}` | The service name of the vote site |
| `{votes}` | The player's total votes |
| `{votes_month}` | The player's votes this calendar month |
| `{count}` | `1` in a normal reward, the step number in a milestone, the number of rewards in `messages.claimed` |
| `{needed}` | Votes still to go, in `vote-party.broadcast` only |

`{prefix}` is not added automatically; a message has it only where you write it.
An empty message (`""`) is not sent. Colours use `&` codes.

With PlaceholderAPI installed, the server jar registers:

| Placeholder | Value |
|---|---|
| `%votebridge_votes%` | Total votes |
| `%votebridge_votes_month%` | Votes this calendar month |
| `%votebridge_queued%` | Rewards waiting in the offline queue |

## Keep these private

`votifier.token`, `rsa/private.key`, `site.key` and `proxy.secret` are
credentials. Keep them out of screenshots, pastes and bug reports. Only
`rsa/public.key` is meant to be shared. `/vb proxysecret` prints to the
console, so after running it the secret is also in `latest.log`.

## Building from source

Requires JDK 17+ and Maven.

```bash
git clone https://github.com/DevKayo/VoteBridge.git
cd votebridge-plugin
mvn package
```

The jars are written to `server/target/` and `proxy/target/`.

## Documentation

- [Setup](docs/SETUP.md): how a vote reaches your server, first install, proxy
  networks, moving from another vote plugin.
- [Configuration](docs/CONFIG.md): every config key, reward recipes, examples.
- [Troubleshooting](docs/TROUBLESHOOTING.md): sorted by symptom, plus common
  questions.

## Support

Bug reports and questions go to
[GitHub issues](https://github.com/DevKayo/VoteBridge/issues). Include
your server and proxy software with versions, the plugin version, the output of
`/vb votifier` and the relevant console lines. Never post your token,
secret or keys.

## License

MIT. See [LICENSE](LICENSE).
