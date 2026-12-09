# Configuration

Reference for every key in `config.yml`, followed by reward recipes and a
network example. For a first install, start with [SETUP.md](SETUP.md).

The file is `plugins/VoteBridge/config.yml` (`plugins/votebridge/` on
Velocity) and is written on the first start. Missing keys fall back to their
defaults, unknown keys are ignored.

Apply changes with `/vb reload`. No key needs a restart: a reload re-reads
the file, re-runs the MinecraftVote.net lookup and retries the Votifier bind.
Errors are reported in the console; in chat you get `messages.reloaded` or
`messages.reload-failed`.

## Contents

- [Server jar and proxy jar](#server-jar-and-proxy-jar)
- [YAML notes](#yaml-notes)
- [debug](#debug)
- [votifier](#votifier)
- [site](#site)
- [vote-links](#vote-links)
- [execute](#execute)
- [proxy](#proxy)
- [messages](#messages)
- [rewards](#rewards)
- [milestones](#milestones)
- [vote-party](#vote-party)
- [offline](#offline)
- [Reward recipes](#reward-recipes)
- [Example: a network](#example-a-network)

## Server jar and proxy jar

Both jars ship their own `config.yml`. The differences:

- `execute` exists only in the proxy config.
- The proxy's `rewards` have no `sound` key.
- On the proxy, `rewards`, `milestones` and `vote-party` are used with
  `execute: PROXY`, or when the proxy has no usable `proxy.secret` and runs
  rewards itself. With `execute: SERVER` the backends' own sections apply.

All other sections (`debug`, `site`, `votifier`, `vote-links`, `proxy`,
`messages`, `offline`) exist in both.

## YAML notes

- Indent with two spaces. Tabs break the file.
- Quote keys that contain dots: `"minecraftvote.net"`.
- Write milestone steps as plain numbers (`5:`), not quoted.
- Quote values that start with `&`: `message: "&aThanks"`.
- YAML reads unquoted `OFF`, `ON`, `YES` and `NO` as booleans. The plugin
  accepts `mode: OFF`, but `mode: "OFF"` is clearer. A message set to unquoted
  `no` or `false` counts as switched off.
- `message: ""` switches a line off. Deleting the key brings back the default.

Unknown values for `execute`, `votifier.mode` and `milestones.period` are
refused, not guessed. See
[config.yml was refused](TROUBLESHOOTING.md#configyml-was-refused).

## debug

```yaml
debug: false
```

With `true`, the plugin also logs which path each vote came in over and one line
per rejected connection with the reason. Accepted votes are logged either way.
Debug output never contains the token, the proxy secret or the private key. The
start-up summary ends in `debug on.` when it is enabled.

## votifier

```yaml
votifier:
  mode: AUTO
  host: "0.0.0.0"
  port: 8192
  token: ""
```

| Key | Default | Description |
|---|---|---|
| `mode` | `AUTO` | `AUTO`: use NuVotifier's event if NuVotifier is installed, otherwise the built-in listener. `SELF`: always the built-in listener. `NUVOTIFIER`: only NuVotifier, no intake without it. `OFF`: no vote intake. |
| `host` | `0.0.0.0` | Address to bind. `0.0.0.0` means all addresses. |
| `port` | `8192` | Port to bind, and the port you give the vote sites. |
| `token` | empty | Votifier v2 token. Generated on first start when empty. |

On Velocity the plugin does not read NuVotifier's votes, so `AUTO` always uses
the built-in listener there and `NUVOTIFIER` receives nothing. Remove NuVotifier
from a Velocity proxy, otherwise both try to bind the same port.

On the first start the plugin generates an RSA keypair in
`plugins/VoteBridge/rsa/` (`public.key`, `private.key`) in the same base64
format NuVotifier uses. An existing NuVotifier pair can be copied in before the
first start.

The token is written into `config.yml` and never printed to the log. It is a
credential, like `private.key`.

## site

Only relevant for MinecraftVote.net. Everything else in the plugin works the
same for every vote site.

```yaml
site:
  enabled: true
  url: "https://minecraftvote.net"
  key: ""
  poll-seconds: 300
```

| Key | Default | Description |
|---|---|---|
| `enabled` | `true` | `false` turns the section off even with a key. Without a key nothing is sent either way. |
| `url` | `https://minecraftvote.net` | Base address. Must start with `https://`. Redirects are not followed, so `https://www.minecraftvote.net` fails with a log line naming the right address. |
| `key` | empty | Your listing's plugin key. Nothing is sent until it is set. |
| `poll-seconds` | `300` | Interval for fetching unrewarded votes. Values below 60 are raised to 60. |

Create the key in your server's dashboard on minecraftvote.net, under
**Plugin & webhook**. It is shown once; if you lose it, create a new one, which
invalidates the old one. Treat it like a password.

With a key set, the plugin:

- looks up your listing shortly after start and on every `/vb reload`, and
  logs its name, rank and monthly votes (see
  [SETUP.md](SETUP.md#5-enter-your-server-at-the-vote-site)). A wrong or
  revoked key logs a warning instead.
- fills in your vote link (see [vote-links](#vote-links));
- every `poll-seconds`, fetches votes for your listing that were not rewarded
  yet, hands them out and marks them as claimed. A vote that already came in
  over Votifier is recognised and not paid again. Votes stay available for about
  24 hours.

Without a key, the start-up log says:

```
[VoteBridge] Site API: off, because site.key in config.yml is empty. Copy the key from the server settings on minecraftvote.net.
```

Put the key in one installation only. On a network that is the proxy. The same
key in two configs makes both poll, and every MinecraftVote.net vote is paid
twice.

## vote-links

```yaml
vote-links:
  - "https://minecraftvote.net/vote/your-server"
```

The links `/vote` shows, in order. The plugin does not contact these sites.

The shipped line is a placeholder. With `site.key` set, the lookup replaces it
with your real vote page, uses it for `/vote` right away and rewrites that one
line in `config.yml`:

```
[VoteBridge] vote-links in plugins\VoteBridge\config.yml still had the example link, so it was filled in with https://minecraftvote.net/vote/mycraft.
```

A line you changed yourself is never touched. If the file cannot be written,
`/vote` still shows the correct link and the log says so. Until the placeholder
is replaced, `/vote` leaves it out; with no other links it answers
`messages.links-empty`.

Add other vote sites by hand:

```yaml
vote-links:
  - "https://minecraftvote.net/vote/mycraft"
  - "https://example-list.net/vote/mycraft"
```

## execute

Proxy jar only.

```yaml
execute: SERVER
```

| Value | Commands run | Use for |
|---|---|---|
| `SERVER` | On the backend the player is on | `give`, `eco give`, kits, anything on a backend |
| `PROXY` | On the proxy console | Proxy-side plugins, network-wide broadcasts |

With `SERVER`, the proxy forwards only the player, the site and the time. The
backend runs the reward from its own `config.yml`, so the server jar and the
`rewards` block must be on every backend, and `proxy.secret` must match.

If the player is not on any backend, the vote goes into the proxy's offline
queue and the player is told `messages.queued` if they are online.

Make sure only one installation handles each vote: set `votifier.mode: "OFF"`
on the backends and point the vote sites at the proxy.

## proxy

```yaml
proxy:
  secret: ""
```

| Key | Default | Description |
|---|---|---|
| `secret` | generated on first start | Shared secret between proxy and backends. Must be identical everywhere. |

Votes forwarded from the proxy are signed with HMAC-SHA256 using this secret,
contain no commands, are valid for 60 seconds and cannot be replayed. A single
server without a proxy can ignore it.

Each jar generates its own random secret on first start, so a new network does
not match. Run `/vb proxysecret` on the proxy console (it is refused for
players in game), paste the value into `proxy.secret` on every backend and run
`/vb reload` there. The first accepted forwarded vote is logged on the
backend.

A message signed with a different secret is ignored and logged at most once
every ten minutes:

```
[VoteBridge] A vote message arrived that is well formed but signed with a different proxy.secret than the one in plugins\VoteBridge\config.yml, so it was ignored. That almost always means a proxy in front of this server has another value: run /vb proxysecret on the proxy console, put that value in here and run /vb reload. Any client can send on this channel, so a single server without a proxy can ignore it. Repeats are logged at most once every 10 minutes.
```

An empty secret is regenerated on the next start or reload, with a warning. If
it cannot be written, a backend ignores forwarded votes and says so, and a proxy
with `execute: SERVER` runs the rewards on its own console so no vote is lost.

The secret is a credential. `/vb proxysecret` writes it to the console, and
therefore to `latest.log`.

## messages

Every text the plugin sends. Missing keys fall back to the default.

- `{prefix}` is a normal placeholder. Nothing is prepended automatically; the
  shipped messages contain it where it belongs.
- `""` switches a message off.
- Colours use `&` codes: `&0` to `&f`, `&l` bold, `&o` italic, `&n` underline,
  `&m` strikethrough, `&r` reset. Any other `&` is left as is.
- Hex colours work as `&#RRGGBB`, for example `&#5BC236`. Clients on 1.16 and
  newer show the exact colour, older ones the nearest of the 16 classic colours.

| Key | Placeholders | Used for |
|---|---|---|
| `prefix` | | What `{prefix}` expands to |
| `links-header` | | First line of `/vote` |
| `links-entry` | `{link}` | One line per vote link |
| `links-empty` | | `/vote` with no links |
| `thanks` | `{player}` `{site}` `{votes}` `{votes_month}` | Fallback for a reward without its own `message` |
| `queued` | `{player}` `{site}` | Proxy jar with `execute: SERVER`, when the voter is on no backend |
| `claimed` | `{count}` | Queued rewards handed out, on join or with `/vote claim`. Not used by the proxy with `execute: SERVER`. |
| `nothing-queued` | | `/vote claim` with nothing waiting |
| `party-started` | `{player}` `{site}` | Broadcast when the vote party triggers |
| `no-permission` | | Missing permission |
| `console-only` | | `/vb proxysecret` run by a player |
| `player-not-found` | `{player}` | `/vb test` with an invalid name |
| `usage` | | `/vb` without or with an unknown argument |
| `reloaded` | | Successful reload |
| `reload-failed` | | Reload not applied; the log says why |
| `test-sent` | `{player}` `{site}` | Reply to `/vb test` |
| `votifier-header` | | First line of `/vb votifier` |
| `votifier-entry` | `{label}` `{value}` | One line per value of `/vb votifier` |
| `votifier-label-mode` | | Label for the intake mode |
| `votifier-label-listening` | | Label for the bound address |
| `votifier-label-key` | | Label for the public key path |
| `votifier-label-token` | | Label for whether the token is set |
| `proxysecret-header` | | First line of `/vb proxysecret` |
| `proxysecret` | `{secret}` | The secret |
| `proxysecret-hint` | | Where to paste it |
| `proxysecret-missing` | | No secret to show |

The values next to the `votifier-label-*` labels stay in English so they can be
compared with what you entered at the vote site.

## rewards

```yaml
rewards:
  default:
    commands: ["give {player} diamond 1"]
    message: "{prefix}You got &#FEE3001 Diamond &7for voting on &f{site}&7. Thank you!"
    broadcast: "{prefix}&f{player} &7voted on &#5BC236{site} &7and got a reward. &8» &f/vote"
    sound: "ENTITY_PLAYER_LEVELUP"
  sites:
    "minecraftvote.net":
      commands: ["give {player} diamond 2"]
      message: "{prefix}You got &#FEE3002 Diamonds &7for voting on &#5BC236MinecraftVote.net&7. Thank you!"
```

| Key | Type | Description |
|---|---|---|
| `commands` | list | Run as console, in order, without a leading slash |
| `message` | string | Private message to the voter |
| `broadcast` | string | Message to everyone online |
| `sound` | string | Bukkit sound name played to the voter. Server jar only. |

Placeholders: `{prefix}` `{player}` `{site}` `{votes}` `{votes_month}`
`{count}`. See the [README](../README.md#placeholders) for their meaning.

Omitting `commands`, `broadcast` or `sound`, or leaving them empty, skips that
part. A reward without a `message`, or with `message: ""`, uses
`messages.thanks` instead; set that to `""` too if the voter should get no
private message.

Commands run as console. Use the console form of player-only commands, for
example `kit vote {player}`. Commands like `eco give` or `crates give` belong to
other plugins; test them in the console first.

`rewards.sites` is matched against the vote's service name, ignoring case. A
site entry replaces `default` entirely for that vote; it is not merged. To find
a site's service name, read the console line for one of its votes:

```
[VoteBridge] Vote for Notch from minecraftvote.net: reward handed out.
```

Or try a name with `/vb test <player> <site>`.

## milestones

```yaml
milestones:
  enabled: true
  period: MONTHLY
  steps:
    5: { commands: ["give {player} gold_ingot 5"], message: "{prefix}&#FEE300★ &7Milestone reached: &f5 votes &7this month!" }
    25: { commands: ["give {player} diamond_block 1"], message: "{prefix}&#FEE300★ &7Milestone reached: &f25 votes &7this month!" }
```

| Key | Default | Description |
|---|---|---|
| `enabled` | `true` | |
| `period` | `MONTHLY` | `MONTHLY` counts the current calendar month (UTC), `TOTAL` all votes ever |
| `steps` | two examples | Vote count mapped to a reward |

A step uses the same keys as a reward (`commands`, `message`, `broadcast`,
`sound`) and is paid in addition to the normal reward. It fires when the count
reaches or passes the number; crossing several steps at once fires each of
them. With `MONTHLY`, steps can be earned again each month; with `TOTAL`, once.

Inside a step, `{count}` is the step number. A vote whose reward was dropped
(see [offline](#offline)) still advances the count, but its milestone reward is
not paid.

Steps can also be written in the indented form used in the
[recipes](#reward-recipes).

## vote-party

```yaml
vote-party:
  enabled: false
  votes-needed: 50
  commands: ["say Vote party!"]
  broadcast: "{prefix}&#FEE300Vote party &7in &f{needed} &7votes. &8» &f/vote"
```

| Key | Default | Description |
|---|---|---|
| `enabled` | `false` | |
| `votes-needed` | `50` | Votes from all players together |
| `commands` | one example | Run once when the count is reached |
| `broadcast` | see above | Progress line on every vote that does not complete the party; `""` to disable |

The counter covers all players and all sites and restarts at zero after the
party. `{needed}` in `broadcast` is the number of votes still missing. The
announcement when the party starts is `messages.party-started`, not this
`broadcast`. `{player}` in the commands is the voter who completed the party,
so use commands that reward everyone online.

## offline

```yaml
offline:
  queue: true
  max-per-player: 50
```

| Key | Default | Description |
|---|---|---|
| `queue` | `true` | Store rewards for players who are offline |
| `max-per-player` | `50` | Maximum stored rewards per player |

Queued rewards are handed out on the player's next join or with `/vote claim`,
and the player sees `messages.claimed`. They are stored under the player's
`queue` in `plugins/VoteBridge/votes.yml`.

A queued vote counts when its reward is handed out: totals, milestones and the
vote party advance on join, not before. `%votebridge_queued%` shows what is
waiting.

A vote that is dropped instead, because the queue is full or `queue` is
`false`, counts immediately but its reward and any milestone reward it unlocks
are lost:

```
[VoteBridge] Queue of Steve is full. The vote for minecraftvote.net still counts, its reward is dropped.
```

## Reward recipes

Commands other than vanilla `give` and `say` are examples from common plugins:
`eco give` is EssentialsX, `lp user` is LuckPerms, `crates give` stands for a
crate plugin. Check the syntax of the plugin you use.

### Items

```yaml
rewards:
  default:
    commands:
      - "give {player} diamond 2"
      - "give {player} golden_apple 1"
    message: "{prefix}&aThanks for voting. You have &f{votes}&a votes."
    broadcast: "{prefix}&f{player} &7voted. &f/vote"
    sound: "ENTITY_PLAYER_LEVELUP"
```

### Crate key at 5 votes, rank at 30

```yaml
rewards:
  default:
    commands:
      - "give {player} iron_ingot 4"
    message: "{prefix}&aThanks for voting. &7This month: &f{votes_month}&7."

milestones:
  enabled: true
  period: MONTHLY
  steps:
    5:
      commands:
        - "crates give {player} vote 1"
      message: "{prefix}&a5 votes this month. &fOne crate key&a added."
    30:
      commands:
        - "lp user {player} parent addtemp voter 30d"
      message: "{prefix}&a30 votes this month. &fVoter rank for 30 days&a."
      broadcast: "{prefix}&f{player} &7reached &f{count}&7 votes this month."
```

### Different reward per site

```yaml
rewards:
  default:
    commands:
      - "give {player} diamond 1"
    message: "{prefix}&aThanks for voting on &f{site}&a."
  sites:
    "minecraftvote.net":
      commands:
        - "give {player} diamond 2"
        - "eco give {player} 250"
      message: "{prefix}&aThanks for voting on MinecraftVote.net. &7Extra coins added."
      broadcast: "{prefix}&f{player} &7voted on &fMinecraftVote.net&7. &f/vote"
    "example-list.net":
      commands:
        - "give {player} diamond 1"
      message: "{prefix}&aThanks for voting on &f{site}&a."
```

Keys are service names, not web addresses, and are quoted because they contain
dots. Sites without an entry use `default`.

### Message only

```yaml
rewards:
  default:
    commands: []
    message: "{prefix}&aThanks for voting, &f{player}&a."
    broadcast: "{prefix}&f{player} &7voted. &f/vote"
```

### Vote party

```yaml
vote-party:
  enabled: true
  votes-needed: 100
  commands:
    - "say The vote party has started, everybody online gets a key"
    - "crates giveall vote 1"
  broadcast: "{prefix}&7Vote party: &f{needed}&7 votes to go."

messages:
  party-started: "{prefix}&6Vote party! Everybody online gets a key."
```

Pick `votes-needed` from your own vote numbers. A party that is never reached
does nothing for anyone.

## Example: a network

A Velocity or BungeeCord proxy takes all votes, rewards run on the backends,
and the MinecraftVote.net key is on the proxy.

Proxy `config.yml`:

```yaml
votifier:
  mode: AUTO
  port: 8192

site:
  key: "the-key-from-your-dashboard"

vote-links:
  - "https://minecraftvote.net/vote/mynetwork"
  - "https://example-list.net/vote/mynetwork"

execute: SERVER
```

Every backend `config.yml`:

```yaml
votifier:
  mode: "OFF"

site:
  key: ""

proxy:
  secret: "the-value-proxysecret-printed"

rewards:
  default:
    commands:
      - "crates give {player} vote 1"
    message: "{prefix}&aThanks for voting on &f{site}&a. &7Total: &f{votes}"
    broadcast: "{prefix}&f{player} &7voted on &f{site}&7. &f/vote"
  sites:
    "minecraftvote.net":
      commands:
        - "crates give {player} vote 1"
        - "eco give {player} 250"
```

- The vote sites point at the proxy's address and port `8192`.
- `proxy.secret` on the backends is the value `/vb proxysecret` printed on
  the proxy console.
- Broadcasts reach only players on the same backend. For network-wide
  broadcasts you need a proxy-side plugin and `execute: PROXY`.
- The key recovers missed MinecraftVote.net votes only; missed votes from other
  sites stay missed.
