# Configuration

Reference for every key in `config.yml` and `menu.yml`, followed by reward
recipes and a network example. For a first install, start with
[SETUP.md](SETUP.md).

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
- [permission-bonus](#permission-bonus)
- [broadcasts](#broadcasts)
- [streaks](#streaks)
- [reminder](#reminder)
- [Reward recipes](#reward-recipes)
- [menu.yml](#menuyml)
- [Vote counts on a network](#vote-counts-on-a-network)
- [Example: a network](#example-a-network)

## Server jar and proxy jar

Both jars ship their own `config.yml`. The differences:

- `execute` exists only in the proxy config.
- The proxy's `rewards` have no `sound` key.
- On the proxy, `rewards`, `milestones` and `vote-party` are used with
  `execute: PROXY`, or when the proxy has no usable `proxy.secret` and runs
  rewards itself. With `execute: SERVER` the backends' own sections apply.

All other sections (`debug`, `site`, `votifier`, `vote-links`, `proxy`,
`messages`, `offline`) exist in both. `reminder`, the reward keys `title`,
`subtitle`, `actionbar` and `sound`, and `menu.yml` are server jar only.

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

`v1` is not in the shipped file; add it under `votifier` to switch Votifier 1 off.

| Key | Default | Description |
|---|---|---|
| `mode` | `AUTO` | `AUTO`: use NuVotifier's event if NuVotifier is installed, otherwise the built-in listener. `SELF`: always the built-in listener. `NUVOTIFIER`: only NuVotifier, no intake without it. `OFF`: no vote intake. |
| `host` | `0.0.0.0` | Address to bind. `0.0.0.0` means all addresses. |
| `port` | `8192` | Port to bind, and the port you give the vote sites. |
| `token` | empty | Votifier v2 token. Generated on first start when empty. |
| `v1` | `true` | `false` turns off votes in the old RSA format of Votifier 1 on the built-in listener. Only v2 (token) votes are taken in then. |

On Velocity the plugin does not read NuVotifier's votes, so `AUTO` always uses
the built-in listener there and `NUVOTIFIER` receives nothing. Remove NuVotifier
from a Velocity proxy, otherwise both try to bind the same port.

On the first start the plugin generates an RSA keypair in
`plugins/VoteBridge/rsa/` (`public.key`, `private.key`) in the same base64
format NuVotifier uses. An existing NuVotifier pair can be copied in before the
first start.

The token is written into `config.yml` and never printed to the log. It is a
credential, like `private.key`.

`/vb reload` (and every change in the `/vb` window) only rebinds the port when
`mode`, `host`, `port`, `token`, `v1`, `debug` or the RSA pair changed, or when
the last bind failed. Otherwise the listener keeps running.

A Votifier vote that arrives a second time with the same player, site and cast
time (the vote site retried a delivery it thought failed) is skipped. Only a
timestamp the site sent counts; a vote without one is never taken for a repeat.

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
  [SETUP.md](SETUP.md#4-enter-your-server-at-the-vote-sites)). A wrong or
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

The links `/vote links` shows, in order. The vote menu takes the link of each
site button from here (see [menu.yml](#menuyml)), and the
[reminder](#reminder) lists them. The plugin does not contact these sites.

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

With `SERVER`, the proxy counts the vote and forwards the player, the site, the
time and the numbers it gave the vote (see
[Vote counts on a network](#vote-counts-on-a-network)). The backend runs the
reward from its own `config.yml`, so the server jar and the `rewards` block
must be on every backend, `proxy.secret` must match, and the proxy and every
backend must run the same VoteBridge version.

If the player is not on any backend, the vote goes into the proxy's offline
queue and the player is told `messages.queued` if they are online.

With `SERVER`, the proxy does not register `/vote`, so the command reaches the
backend and opens its vote menu. With `PROXY`, or while the proxy has no usable
`proxy.secret` and runs the rewards itself, it registers `/vote` and answers
with chat links. A `/vb reload` that changes `execute` switches this over.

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

Every forwarded vote has an id that stays the same when the proxy sends it
again, also after a proxy restart. A vote the proxy gets no confirmation for
within 90 seconds is sent again on the player's next join. Each backend
remembers the ids it handled in `votes.yml` (the last 64 per player, until 60
days after the player's last vote there), so the same backend does not pay a
vote twice when its confirmation got lost. When the voter already left, the
backend confirms over any other player on it. Only if nobody is left on that
backend to carry the confirmation can the resend reach another backend, which
does not know the id and pays the vote.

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
- Hex colours work as `&#RRGGBB`, for example `&#ABFF64`. Clients on 1.16 and
  newer show the exact colour, older ones the nearest of the 16 classic colours.

| Key | Placeholders | Used for |
|---|---|---|
| `prefix` | | What `{prefix}` expands to |
| `links-header` | | First line of `/vote links`, and of `/vote` when the menu is off |
| `links-entry` | `{link}` | One line per vote link; opens the link when clicked (server jar) |
| `links-hover` | `{link}` | Tooltip over a clickable vote link, also in the reminder. Server jar only. |
| `links-empty` | | `/vote links` with no links |
| `thanks` | `{player}` `{site}` `{votes}` `{votes_month}` `{streak}` | Fallback for a reward without its own `message` |
| `queued` | `{player}` `{site}` | Proxy jar with `execute: SERVER`, when the voter is on no backend |
| `claimed` | `{count}` | Queued rewards handed out, on join or with `/vote claim`. Not used by the proxy with `execute: SERVER`. |
| `nothing-queued` | | `/vote claim` with nothing waiting |
| `claim-later` | | `/vote claim` while `config.yml` cannot be read; the rewards stay queued. Server jar only. |
| `party-started` | `{player}` `{site}` | Broadcast when the vote party triggers |
| `no-permission` | | Missing permission |
| `players-only` | | `/vote claim` run from the console |
| `console-only` | | `/vb proxysecret` run by a player |
| `player-not-found` | `{player}` | `/vb test` with an invalid name |
| `usage` | | `/vb` without or with an unknown argument |
| `reloaded` | | Successful reload |
| `reload-failed` | | Reload not applied; the log says why |
| `menu-reload-failed` | | `config.yml` reloaded but `menu.yml` could not be read. Server jar only. |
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
    message: "{prefix}You got &#FCD05C1 Diamond &7for voting on &f{site}&7. Thank you!"
    broadcast: "&#FEE300&lVOTE &7▷ &#FEE300{player} &7voted and received a gift! &8(&7/vote&8)"
    sound: "ENTITY_PLAYER_LEVELUP"
  sites:
    "minecraftvote.net":
      commands: ["give {player} diamond 2"]
      message: "{prefix}You got &#FCD05C2 Diamonds &7for voting on &#ABFF64MinecraftVote.net&7. Thank you!"
```

| Key | Type | Description |
|---|---|---|
| `commands` | list | Run as console, in order, without a leading slash |
| `message` | string | Private message to the voter |
| `broadcast` | string | Message to everyone online. See also [broadcasts](#broadcasts). |
| `sound` | string | Sound played to the voter, `ENTITY_PLAYER_LEVELUP` or `entity.player.levelup`. Server jar only. |
| `title` | string | Large text in the middle of the screen. Server jar only. |
| `subtitle` | string | Smaller line under the title. Server jar only. |
| `actionbar` | string | Line above the hotbar. Server jar only. |
| `chance` | list | Extras that only happen sometimes, see below |
| `random` | list | A pool of rewards, one of which is picked on every vote, see below |

Placeholders: `{prefix}` `{player}` `{site}` `{votes}` `{votes_month}`
`{streak}` `{count}`. See the [README](../README.md#placeholders) for their
meaning.

### chance and random

Every entry of `chance` is a reward of its own (any of the keys above) plus a
`chance` from `0` to `1`, or a percentage in quotes. It is rolled separately
on every vote:

```yaml
rewards:
  default:
    commands: ["give {player} diamond 1"]
    chance:
      - chance: 0.1          # one vote in ten
        commands: ["give {player} emerald 1"]
        message: "{prefix}&#FCD05CLucky! &7You also got an emerald."
      - chance: "1%"
        commands: ["crates give {player} rare 1"]
        broadcast: "{prefix}&f{player} &7found a &#FCD05Crare key&7!"
```

`random` is a pool. Exactly one entry is picked per vote, in proportion to its
`weight` (default `1`): with weights 3 and 1, the first is picked three times
out of four.

```yaml
rewards:
  default:
    random:
      - weight: 3
        commands: ["give {player} iron_ingot 8"]
      - weight: 1
        commands: ["give {player} gold_ingot 8"]
        message: "{prefix}&7You got &#FCD05Cgold&7 this time."
```

The main reward is always paid; `chance` extras and the `random` pick come on
top. Both work in `rewards.default`, `rewards.sites`, milestone and streak
steps and `permission-bonus`. A chance outside 0 to 1 or a weight below 1 is
refused when the config loads, with the key in the error.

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
    5: { commands: ["give {player} gold_ingot 5"], message: "{prefix}&#FCD05C★ &7Milestone reached: &f5 votes &7this month!" }
    25: { commands: ["give {player} diamond_block 1"], message: "{prefix}&#FCD05C★ &7Milestone reached: &f25 votes &7this month!" }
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

Steps can also be written on one line in braces:
`5: { commands: ["give {player} gold_ingot 5"] }`.

On a network with `execute: SERVER` the proxy counts the votes, so every step
is paid exactly once, on the backend that receives the vote that reaches it.
See [Vote counts on a network](#vote-counts-on-a-network).

## vote-party

```yaml
vote-party:
  enabled: false
  votes-needed: 50
  commands: ["say Vote party!"]
  broadcast: "&#FEE300&lVOTE &7▷ &#FEE300Vote party &7in &f{needed} &7votes. &8(&7/vote&8)"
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

On a network with `execute: SERVER` the proxy numbers every vote, and the
party starts once for the whole network: on the backend that receives the vote
that completes it. Every backend needs the same `votes-needed`. The party then
runs the commands of that backend.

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

`votes.yml` is written within a second after a vote, a queue change or a mark
against double rewards, and every 30 seconds otherwise. The first save of a day
copies the file as it was to `backups/`, and the last seven copies are kept. To
go back to one, stop the server and copy it over `votes.yml`.

A queued vote counts when its reward is handed out: totals, milestones and the
vote party advance on join, not before. `%votebridge_queued%` shows what is
waiting.

A vote that is dropped instead, because the queue is full or `queue` is
`false`, counts immediately but its reward and any milestone reward it unlocks
are lost:

```
[VoteBridge] Queue of Steve is full. The vote for minecraftvote.net still counts, its reward is dropped.
```

## permission-bonus

```yaml
permission-bonus:
  "votebridge.bonus.vip":
    commands: ["give {player} diamond 1"]
    message: "{prefix}&#FCD05CVIP bonus: &7one more diamond."
  "votebridge.bonus.mvp":
    commands: ["give {player} diamond 2"]
```

Extra rewards for players who have a permission, paid on top of the normal
reward of every vote. Each entry is a reward with all the usual keys. A player
with several of the permissions gets every matching bonus. The permission is
checked when the reward is handed out, so it only applies to players who are
online then (also when queued rewards are claimed). Any permission name works;
`votebridge.bonus.<name>` is only a convention. Give it with your permission
plugin, for example `lp group vip permission set votebridge.bonus.vip`. On
Spigot and Paper, operators have every permission that no plugin declares, so
they get such bonuses too; the shipped `votebridge.bonus.vip` is declared with
`default: false`, so it has to be given explicitly.

## broadcasts

```yaml
broadcasts:
  enabled: true
  cooldown-seconds: 300
```

| Key | Default | Description |
|---|---|---|
| `enabled` | `true` | `false` switches off every reward `broadcast`, the milestone and streak broadcasts and the vote party progress line. `messages.party-started` is still sent. |
| `cooldown-seconds` | `0` (shipped: `300`) | After one of a player's votes is announced, the broadcasts of their next votes are skipped for this long. Voting on five sites in a row is then announced once. `0` announces every vote. |

The cooldown only quiets the normal vote broadcast. Milestones and streak
steps are always announced (unless `enabled` is `false`), since they are rare.

## streaks

```yaml
streaks:
  enabled: false
  steps:
    7:
      commands: ["give {player} diamond 3"]
      message: "{prefix}&#FCD05C★ &f7 days &7in a row!"
    30:
      commands: ["give {player} netherite_ingot 1"]
      broadcast: "&#FEE300&lVOTE &7▷ &#FEE300{player} &7voted &f30 days &7in a row! &8(&7/vote&8)"
```

A streak counts days in a row on which the player voted at least once. Days
are UTC days. Voting again on the same day does not lengthen it; missing a day
starts over at 1. A step is paid on the first vote of the day the streak
reaches it, with `{count}` set to the number of days. Steps are rewards with
all the usual keys.

The current streak is `{streak}` in reward texts, `%votebridge_streak%` with
PlaceholderAPI and `{streak}` in the vote menu. It shows `0` once a day was
missed. Like the other counts, a queued vote counts for the streak on the day
it is handed out.

## reminder

Server jar only.

```yaml
reminder:
  enabled: true
  on-join: true
  interval-minutes: 60
  after-hours: 24
  message:
    - "{prefix}You can vote and support the server! &7(/vote)"
```

| Key | Default | Description |
|---|---|---|
| `enabled` | `false` (shipped: `true`) | Reminders on or off. A `config.yml` from before 1.2.0 has no `reminder` section, so its players get no reminders until you add one or switch them on in `/vb`. |
| `on-join` | `true` | Remind a few seconds after joining. With `false` the first reminder comes after `interval-minutes`. |
| `interval-minutes` | `60` | Remind again after this many minutes online. `0` reminds on join only. |
| `after-hours` | `24` | Only players whose last vote is at least this many hours ago, or who never voted, are reminded |
| `message` | see above | The lines sent |

A line that contains `{link}` or `{link_short}` is sent once for every entry of
`vote-links` and opens that link when clicked. Other placeholders: `{prefix}`
`{player}`. `{link_short}` is the link without `https://` and `www.`, easier to
read for Bedrock players, who cannot click links. Players without
`votebridge.use` are not reminded, and nobody is reminded while `vote-links`
has no real link.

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
      broadcast: "&#FEE300&lVOTE &7▷ &#FEE300{player} &7voted and received a gift! &8(&7/vote&8)"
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

### Money

```yaml
rewards:
  default:
    commands:
      - "eco give {player} 250"
    message: "{prefix}&7You got &#FCD05C$250 &7for voting. Thank you!"
```

### Rank for 30 days

```yaml
milestones:
  enabled: true
  period: MONTHLY
  steps:
    20:
      commands:
        - "lp user {player} parent addtemp voter 30d"
      message: "{prefix}&#FCD05C★ &7You are a &fVoter &7for 30 days."
```

### Random reward

```yaml
rewards:
  default:
    commands: ["give {player} diamond 1"]
    random:
      - weight: 6
        commands: ["give {player} iron_ingot 16"]
      - weight: 3
        commands: ["give {player} gold_ingot 8"]
      - weight: 1
        commands: ["crates give {player} vote 1"]
        message: "{prefix}&#FCD05CJackpot! &7A crate key on top."
    chance:
      - chance: "2%"
        commands: ["give {player} totem_of_undying 1"]
        broadcast: "{prefix}&f{player} &7got a &#FCD05Ctotem &7from voting!"
```

### VIP bonus

```yaml
permission-bonus:
  "votebridge.bonus.vip":
    commands: ["give {player} diamond 1"]
    message: "{prefix}&#FCD05CVIP bonus: &7one more diamond."
  "votebridge.bonus.mvp":
    commands: ["crates give {player} vote 1"]
    message: "{prefix}&#FCD05CMVP bonus: &7an extra crate key."
```

To double a reward for VIPs, give the bonus the same commands as the reward.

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

## The admin window

`/vb` (alias for `/votebridge`) opens the admin window for operators and
anyone with `votebridge.admin`. It edits these keys of `config.yml` for you:
`rewards.default.commands`, `vote-links`, `site.key`, `broadcasts.enabled` and
`reminder.enabled`. It writes the lines in place, so comments stay, and then
reloads. Text you type in the chat (a command, a link, a key) is only taken
from the player who clicked the button, `cancel` stops it, and it ends by itself
after two minutes (15 for the key). A site with its own entry under
`rewards.sites` keeps that reward; the window names those sites. If a section is
written in a way the window cannot change, it says so and the console names it.
All other keys stay in the file; see below.

## menu.yml

Server jar only. `/vote` opens a chest menu for players: one button per vote
site with a live cooldown, the player's own numbers, the top voters of the
month, a claim button while rewards wait and any items of your own. A click on a site button closes the menu and sends a chat message with a
clickable link to the vote page.

The file is `plugins/VoteBridge/menu.yml`. It is written on the first start,
also on servers that update from an older version. `/vb reload` reloads it
together with `config.yml`.

- The console always gets the chat links, and so does everybody with
  `enabled: false`. `/vote links` prints them for everyone.
- A wrong value never takes the menu away. It is logged with its key and
  replaced: an unknown material becomes `PAPER` (the filler
  `GRAY_STAINED_GLASS_PANE`), a slot outside the menu leaves that item out, a
  number out of range is clamped, a misspelled key is named. Only a file that
  is not valid YAML is refused; the menu then stays as it was (or `/vote`
  prints the chat links if it never loaded) and `/vb reload` answers
  `messages.menu-reload-failed`.

  ```
  [VoteBridge] menu.yml: sites.minecraftvote.material: "EMERALDD" is not an item on this server version, so PAPER is shown instead. Names are listed at https://jd.papermc.io/paper/1.21/org/bukkit/Material.html
  [VoteBridge] menu.yml: items.close.slot: 40 is not a slot of this menu. With 4 rows the slots are 0 to 35. The item is left out.
  ```

- Items cannot be taken out or moved in: every click and drag is cancelled
  while the menu is open, including shift-clicks, number keys and the offhand
  key. The menu is recognised by its inventory holder, not by its title, so
  renaming it is safe.
- On Folia the menu opens and clicks run on the player's own region thread.
- Bedrock players (Geyser and Floodgate) get the same chest menu. They cannot
  click links in chat, so keep the address visible in the message (the shipped
  message shows `{link_short}`).
- Names and lore are never italic unless you write `&o`, and the tooltips of
  enchantments, attributes and similar are hidden.

Slots count from 0, left to right and top to bottom. A row has 9 slots, so in a
menu with 4 rows the slots are 0 to 35:

```
 0  1  2  3  4  5  6  7  8
 9 10 11 12 13 14 15 16 17
18 19 20 21 22 23 24 25 26
27 28 29 30 31 32 33 34 35
```

### Top level

| Key | Default | Description |
|---|---|---|
| `enabled` | `true` | `false`: `/vote` prints the chat links instead |
| `title` | `&8Vote` | Window title. `{player}` is the viewer. |
| `rows` | `4` | Height, 1 to 6 |
| `sounds.open` | empty | Sound when the menu opens, `""` for none |
| `sounds.click` | empty | Sound when a button is clicked |
| `filler` | see below | The background item |
| `sites` | none | The vote site buttons |
| `site-defaults` | see below | Lore and message shared by every site button |
| `items` | none | `stats`, `top-voters`, `claim`, `close` |
| `custom-items` | none | Your own items |
| `texts` | see below | Status texts and chat texts |
| `time` | see below | How durations are written |
| `progress-bar` | see below | How bars are drawn |

### Keys of every item

| Key | Default | Description |
|---|---|---|
| `enabled` | `true` | `false` leaves the item out |
| `slot` | required | Where the item sits |
| `material` | `PAPER` | Any item of the server version, like `GRASS_BLOCK` or `minecraft:emerald` |
| `name` | empty | Item name |
| `lore` | none | Lines under the name |
| `glow` | `false` | Enchantment shine |
| `model-data` | `0` | Custom model data for resource packs, `0` for none |
| `viewer-head` | `false` | With `material: PLAYER_HEAD`, shows the skin of the player who opened the menu |

### filler

```yaml
filler:
  material: GRAY_STAINED_GLASS_PANE
  name: " "
  slots: border
```

`slots` is `border` (the outer ring), `all`, `none`, or a list of slots and
ranges such as `[0, 1, "9-17"]`. `material: AIR` (or `EMPTY`, `NONE`) leaves
the background empty. Every other item is placed on top of the filler.

### sites

```yaml
sites:
  minecraftvote:
    slot: 13
    material: GRASS_BLOCK
    site: "minecraftvote.net"
    name: "&#ABFF64&lMINECRAFTVOTE.NET"
    lore:
      - "&8ᴠᴏᴛᴇ ꜱɪᴛᴇ #{number}"
      - ""
      - "&#ABFF64| &7Reward: &#FCD05C2 Diamonds"
```

The key (`minecraftvote`) is only a name for you. Buttons are numbered in the
order they are listed (`{number}`).

| Key | Default | Description |
|---|---|---|
| `site` | required | The service name the vote site sends with its votes. The cooldown only counts votes with this name. The console shows it on every vote: `Vote for Steve from minecraftvote.net`. |
| `link` | from `vote-links` | The vote page. Without it, the entry of `vote-links` whose address is `site` or a subdomain of it is used, so the link that `site.key` fills in for MinecraftVote.net works without setting it twice. Set it for sites whose service name differs from their address. |
| `cooldown-hours` | `site-defaults.cooldown-hours` (24) | How long after a vote on this site the button shows a cooldown, 1 to 720. For `minecraftvote.net`, 24 means until 00:00 UTC, when the site lets everyone vote again |
| `lore-ready` | `site-defaults.lore-ready` | Added below `lore` while the player can vote on this site |
| `lore-waiting` | `site-defaults.lore-waiting` | Added below `lore` during the cooldown, or while the link is missing |
| `message` | `site-defaults.message` | Sent on click |

A button without a usable link (no matching entry in `vote-links`, or the
example link that has not been replaced yet) shows `texts.status-no-link`, and
a click sends `texts.no-link` instead of the message. A link without `https://`
gets it added; anything that is not an `http` or `https` address is not used.

In `message`, every line that contains `{link}` or `{link_short}` opens the
vote page when clicked and shows `texts.link-hover` on hover. A click during
the cooldown still sends the link, since vote sites have their own rules.

The cooldown is counted from the time the vote was cast, per site. Vote times
are kept for 31 days and for at most 16 sites per player.

Placeholders in site buttons: `{site}` `{link}` `{link_short}` `{number}`
`{status}` (ready, cooldown or no link) `{cooldown}` (time left, empty when
ready) `{last_vote}` (on this site), and all placeholders of `items.stats`.

### site-defaults

```yaml
site-defaults:
  cooldown-hours: 24
  lore-ready: ["", "{status}", "", "&#FCD05C▷ &#FCD05C&l&nCLICK&r &#FCD05Cfor the vote link"]
  lore-waiting: ["", "{status}", "&8Last vote: {last_vote}"]
  message:
    - ""
    - " &#ABFF64&l★ &7▷ &#ABFF64&lVOTE"
    - ""
    - " &7Thanks for supporting the server!"
    - ""
    - " &#ABFF64▶ &fLink: &#ABFF64&n{link_short}"
    - ""
```

Shared by every site button that does not set the key itself.

### items.stats

The player's own numbers. Its placeholders work in every item of the menu:

| Placeholder | Value |
|---|---|
| `{player}` | The player who opened the menu |
| `{votes}` | Total votes |
| `{votes_month}` | Votes this calendar month |
| `{streak}` | Days in a row with a vote |
| `{queued}` | Rewards waiting in the offline queue |
| `{last_vote}` | `texts.last-vote` with the time since the last vote, or `texts.last-vote-never` |
| `{status}` | `texts.status-ready` if any site button is ready, otherwise the shortest cooldown |
| `{milestone_votes}` | The count milestones use (this month or in total, after `milestones.period`) |
| `{milestone_next}` | The next milestone step, `-` when all are reached |
| `{milestone_left}` | Votes until the next step |
| `{milestone_bar}` `{milestone_percent}` | Progress towards the next step |
| `{party_votes}` `{party_needed}` `{party_left}` | Vote party progress |
| `{party_bar}` `{party_percent}` | Vote party progress as bar and percentage |

A lore line that is only `{milestone_lines}`, `{party_lines}` or
`{queued_lines}` is replaced by the lines of the block with that name, and
removed when it does not apply:

| Key | Shown when |
|---|---|
| `milestone-lines` | Milestones are on and a step is still ahead |
| `milestone-done-lines` | Milestones are on and every step is reached |
| `party-lines` | The vote party is on |
| `queued-lines` | Rewards are waiting |

### items.top-voters

| Key | Default | Description |
|---|---|---|
| `size` | `5` | How many players, 1 to 10 |
| `entry` | `{rank_color}#{rank} &f{player} &8- &7{votes}` | One line per player. Here `{player}` and `{votes}` are that player's name and votes this month. |
| `rank-colors` | none | `{rank_color}` for place 1, 2, 3 ...; places past the end use the last entry |
| `empty` | `&7Nobody has voted this month yet.` | The line when nobody voted yet |

A lore line that is only `{top_lines}` is replaced by the entries. On a network
the list covers every backend (see
[Vote counts on a network](#vote-counts-on-a-network)).

### items.claim and items.close

`claim` is only shown while rewards wait in the offline queue; a click hands
them out like `/vote claim`. When it is hidden, its slot shows the filler.
`close` closes the menu. Both use the item keys above.

### custom-items

```yaml
custom-items:
  corners:
    material: LIME_STAINED_GLASS_PANE
    name: " "
    slots: [0, 1, 9, 7, 8, 17, 18, 27, 28, 26, 34, 35]
  shop:
    slot: 30
    material: EMERALD
    name: "&#FCD05C&lVOTE SHOP"
    commands: ["shop vote"]
    run-as: PLAYER
    close: true
```

| Key | Default | Description |
|---|---|---|
| `slot` or `slots` | required | One slot, or a list of slots and ranges |
| `commands` | none | Run on click, without the slash. `{player}` and the stats placeholders work. |
| `run-as` | `PLAYER` | `PLAYER` runs them as the clicking player (with their permissions), `CONSOLE` as the console |
| `close` | `false` | Close the menu on click |

An item without commands is decoration. Custom items are placed above the
filler and below the other items.

### texts, time and progress-bar

| Key | Default | Placeholders |
|---|---|---|
| `texts.status-ready` | `&#ABFF64✔ &fReady to vote!` | |
| `texts.status-cooldown` | `&#FF0072✗ &fCooldown: &#FF0072{time}` | `{time}` |
| `texts.status-no-link` | `&#FF0072✗ &fLink not set up yet` | |
| `texts.last-vote` | `&f{time} ago` | `{time}` |
| `texts.last-vote-never` | `&fnever` | |
| `texts.no-link` | `{prefix}&#FF0072The vote link for &f{site} &#FF0072is not set up yet.` | `{prefix}` `{site}` |
| `texts.link-hover` | `&#ABFF64Click to open the vote page` | `{site}` `{link}` |
| `time.days` | `{days}d {hours}h` | `{days}` `{hours}` `{minutes}` `{seconds}` |
| `time.hours` | `{hours}h {minutes}m` | same |
| `time.minutes` | `{minutes}m` | same |
| `time.seconds` | `{seconds}s` | same |
| `progress-bar.length` | `10` | 1 to 40 symbols |
| `progress-bar.symbol` | `■` | |
| `progress-bar.filled` | `&#ABFF64` | Colour of the reached part |
| `progress-bar.empty` | `&8` | Colour of the rest |

A duration uses the largest unit that is not zero: `time.days` from one day,
`time.hours` from one hour and so on.

### A complete small menu

Three rows, two vote sites, the stats in the middle, no top list:

```yaml
enabled: true
title: "&8Vote for &#3B8526&lMyCraft"
rows: 3
sounds:
  open: "BLOCK_CHEST_OPEN"
  click: "UI_BUTTON_CLICK"
filler:
  material: BLACK_STAINED_GLASS_PANE
  name: " "
  slots: all
sites:
  minecraftvote:
    slot: 11
    material: GRASS_BLOCK
    site: "minecraftvote.net"
    name: "&#ABFF64&lMINECRAFTVOTE.NET"
    lore: ["&7Reward: &#FCD05C2 Diamonds"]
  example:
    slot: 15
    material: EMERALD
    site: "example-list.net"
    link: "https://example-list.net/vote/mycraft"
    cooldown-hours: 12
    name: "&#ABFF64&lEXAMPLE-LIST.NET"
    lore: ["&7Reward: &#FCD05C1 Diamond"]
site-defaults:
  lore-ready: ["", "{status}", "&#FCD05C▷ Click for the link"]
  lore-waiting: ["", "{status}"]
  message:
    - "{prefix}Vote here: &#ABFF64&n{link}"
items:
  stats:
    slot: 13
    material: PLAYER_HEAD
    viewer-head: true
    name: "&#ABFF64&l{player}"
    lore:
      - "&7Votes: &f{votes} &8(&f{votes_month} &7this month&8)"
      - "&7Streak: &f{streak} &7days"
      - "{party_lines}"
    party-lines:
      - "&7Vote party: {party_bar} &f{party_left} &7to go"
  claim:
    slot: 22
    material: CHEST
    glow: true
    name: "&#FCD05C&lCLAIM {queued} REWARD(S)"
```

The shipped `menu.yml` has the full default design with comments: a clean
three row menu without a frame. Your stats sit on the left (slot 10), the
vote site buttons in the middle (slot 12 and up). The top voters are in the
file as an optional item (slot 16). The claim button appears in the bottom row while rewards
wait. A frame (`filler`), `corners` and a close button are in the file as
commented examples if you want them.

## Vote counts on a network

With the proxy jar and `execute: SERVER`, the proxy is the one place that
counts votes. When it hands a vote to the backend the player is on, it gives
the vote its numbers first: the player's total, monthly votes and streak
including this vote, and the vote's place in a network-wide sequence. The
backend uses those numbers for the reward texts, milestones, streak steps and
the vote party instead of counting on its own. So:

- `{votes}`, `{votes_month}`, `{streak}`, the placeholders and the menu show
  the same numbers on every backend.
- Every milestone and streak step is paid once, on the backend that receives
  the vote that reaches it.
- The vote party starts once per network, on the backend that receives the
  vote that completes it. Every backend needs the same
  `vote-party.votes-needed`; the party runs that backend's commands.
- When a player joins a backend, the proxy also sends that player's numbers,
  their last vote per site (for the menu cooldowns) and the network's top
  voters of the month there.

A vote for a player who is on no backend waits on the proxy and gets its
numbers when the player joins one, just like a single server counts a queued
vote when its reward is paid. A vote that is sent again because the backend
did not confirm it keeps its numbers and is not counted twice.

Updating an existing network keeps the counts players already have: the
higher of the backend's and the proxy's count wins, and the backend passes it
back to the proxy in its confirmation. Until a player's first vote after the
update, a backend shows what it counted before.

The proxy and every backend must run the same VoteBridge version. A backend
that receives a vote from an older proxy refuses it and logs:

```
[VoteBridge] The proxy sent a vote in the format of VoteBridge 1.1 or older, so it was not accepted. The proxy keeps it and sends it again later. Update the proxy jar to the same version as this server; both sides have to run the same version.
```

The proxy keeps such a vote and sends it again later, so nothing is lost while
you update. An older backend cannot read the new format; the proxy then logs
that a backend did not confirm a vote and names a version mismatch as one of
the causes.

With `execute: PROXY`, the proxy counts and rewards on its own, as before.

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
    broadcast: "&#FEE300&lVOTE &7▷ &#FEE300{player} &7voted and received a gift! &8(&7/vote&8)"
  sites:
    "minecraftvote.net":
      commands:
        - "crates give {player} vote 1"
        - "eco give {player} 250"
```

- The vote sites point at the proxy's address and port `8192`.
- `proxy.secret` on the backends is the value `/vb proxysecret` printed on
  the proxy console.
- Vote counts, milestones and the vote party are network-wide (see
  [Vote counts on a network](#vote-counts-on-a-network)). Every backend needs
  the same `vote-party.votes-needed`.
- Broadcasts reach only players on the same backend. For network-wide
  broadcasts you need a proxy-side plugin and `execute: PROXY`.
- The key recovers missed MinecraftVote.net votes only; missed votes from other
  sites stay missed.
