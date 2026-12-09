# Setup

How a vote reaches your server, a first install on a single server, and what a
proxy network needs on top. Every key is described in [CONFIG.md](CONFIG.md);
if something does not work, see [TROUBLESHOOTING.md](TROUBLESHOOTING.md).

Nothing in this plugin needs a restart. `/vb reload` re-reads the config,
re-runs the MinecraftVote.net lookup and retries the Votifier bind.

On Velocity the data folder is `plugins/votebridge/` (lower case). Wherever
these docs say `plugins/VoteBridge/`, use that path on a Velocity proxy.

## Contents

- [How a vote travels](#how-a-vote-travels)
- [Votifier 1 or Votifier 2](#votifier-1-or-votifier-2)
- [First setup, step by step](#first-setup-step-by-step)
- [A proxy network](#a-proxy-network)
- [Moving over from another vote plugin](#moving-over-from-another-vote-plugin)
- [Glossary](#glossary)

## How a vote travels

1. A player votes for your server on a vote site.
2. The site opens a connection to your server on the Votifier port (`8192` by
   default). This is why the port has to be open and forwarded: if the site
   cannot reach it, the plugin never learns about the vote.
3. The plugin checks that the vote really comes from the site (RSA for
   Votifier 1, an HMAC token for Votifier 2) and discards it otherwise.
4. The vote carries the site's service name, for example `minecraftvote.net`.
   If `rewards.sites` has an entry for that name it is used, otherwise
   `rewards.default`.
5. If the player is online, the reward runs: commands on the console, the
   message, the broadcast, the sound. The vote also advances the player's
   totals, their milestone progress and the vote party counter. If the player
   is offline, the reward goes into the offline queue and is handed out on
   their next join. The queue is capped per player, so someone returning after
   a year does not run hundreds of commands at once.

### Votes cast while your server was down

Votifier is a push: a vote cast while your server is offline never arrives.
For MinecraftVote.net listings, a plugin key in `site.key` lets the plugin
fetch such votes afterwards, for up to about 24 hours, without paying any vote
twice. Other sites offer no way to do this. Without a key the plugin sends
nothing (see [CONFIG.md](CONFIG.md#site)).

## Votifier 1 or Votifier 2

The vote site decides which one it uses. Its form asks either for a public key
or for a token.

- Votifier 1 wants a public key. On the first start the plugin creates
  `plugins/VoteBridge/rsa/public.key` and `private.key`. Paste the contents
  of `public.key` into the site's form. The public key is not secret;
  `private.key` is and never leaves your server.
- Votifier 2 wants a token (some forms say "secret"). On the first start the
  plugin generates one into `votifier.token` in `config.yml`. Paste that value
  into the site's form. Anyone who has the token can send your server votes,
  so treat it like a password.

If a site supports both, either works.

## First setup, step by step

For a single server without a proxy.

### 1. Install the jar

Put `votebridge-server-<version>.jar` into `plugins/`. Nothing else is
required. For a proxy, see [A proxy network](#a-proxy-network).

### 2. Start the server once

The plugin creates:

```
plugins/VoteBridge/
  config.yml
  rsa/
    public.key
    private.key
```

`config.yml` now contains a generated `votifier.token` and a generated
`proxy.secret` (unused on a single server). Vote counts and the offline queue
are stored in `votes.yml`, which appears once there is something to save.

The console shows something like this:

```
[VoteBridge] A votifier token was generated and written to plugins\VoteBridge\config.yml. Copy the value of votifier.token from there into the server settings of your vote site.
[VoteBridge] VoteBridge 1.1.1 is up. Vote intake: the built in listener on 0.0.0.0:8192, public key for older vote sites in plugins\VoteBridge\rsa\public.key.
[VoteBridge] Role: single server, and ready as a backend: forwarded votes are accepted on channel votebridge:votes as soon as proxy.secret here is the same value as on the proxy. The first forwarded vote that arrives says so in this log.
[VoteBridge] Site API: off, because site.key in config.yml is empty. Copy the key from the server settings on minecraftvote.net.
[VoteBridge] Rewards: the default plus 1 vote site, milestones on, vote party off, 1 vote link.
```

The second line tells you where votes come in. The `Role` line only matters
behind a proxy. `Site API: off` is normal until you paste a key. The last line
summarises your config. `/vb votifier` shows the intake status at any time.

### 3. Test the reward

```
/vb test YourName
```

This runs the full reward path as if a vote had arrived. If it works, your
reward config is fine and any later problem is on the network side. Test votes
count towards totals, milestones and the vote party, so use a throwaway name on
a live server.

### 4. Open the port

The vote site connects to your server, so port `8192` (TCP) has to be reachable
from the internet:

- open it in the machine's firewall (`ufw allow 8192/tcp`, Windows Firewall or
  your panel);
- if you rent the server, open or forward it in your host's panel as well. Many
  hosts only allow a fixed port range.

If your host gives you a different port, set `votifier.port` to it and give the
vote sites that number.

### 5. Enter your server at the vote site

In your listing's Votifier settings:

| Field | Value |
|---|---|
| Host or IP | The address players connect to |
| Port | `votifier.port`, default `8192` |
| Token or public key | `votifier.token` from `config.yml`, or the full contents of `rsa/public.key` |

Paste the public key completely, including line breaks.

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

The same lookup replaces the placeholder link in `vote-links` with your real
vote page (see [CONFIG.md](CONFIG.md#vote-links)).

Other vote sites have no lookup. Add their vote page URLs by hand:

```yaml
vote-links:
  - "https://minecraftvote.net/vote/mycraft"
  - "https://example-list.net/vote/mycraft"
```

### 6. Check that a real vote arrives

1. Use the site's test button (on MinecraftVote.net, the Votifier tester in the
   dashboard). If it fails, the problem is the port, the host or the
   credentials, not your rewards.
2. Watch the console. Every accepted vote is logged, without `debug`:

   ```
   [VoteBridge] Vote for Notch from minecraftvote.net: reward handed out.
   ```

   The name after `from` is the service name to use under `rewards.sites`. For
   an offline player the line ends in `the reward waits for the next join`.
3. If nothing shows up, set `debug: true` and `/vb reload`. Rejected
   connections are then logged with the reason. Turn it off afterwards.
4. Vote for real while logged in and check that the reward arrives.

### 7. Set your rewards

Edit `rewards.default`, then:

```
/vb reload
/vb test YourName
```

Commands run as console, so player-only commands do nothing; use the console
form, for example `kit vote {player}`. Commands such as `eco give` or
`crates give` come from your economy or crate plugin. If a command works when
you type it into the console, it works here. Ready-made blocks are in
[CONFIG.md](CONFIG.md#reward-recipes).

## A proxy network

On Velocity or BungeeCord, the vote sites normally send votes to the proxy: it
has one public address and is up whenever the network is.

1. Put `votebridge-proxy-<version>.jar` into the proxy's `plugins/`.
2. Put `votebridge-server-<version>.jar` on each backend that should hand
   out rewards.
3. Start everything once so all config files exist.
4. On the proxy console, run `/vb proxysecret`. Both jars generate their own
   secret on first start, so a fresh network does not match yet; the proxy's
   value is the one that counts. The command is refused for players in game.
5. Paste that value into `proxy.secret` in every backend's `config.yml`.
6. Run `/vb reload` on each backend.

The first forwarded vote a backend accepts is logged once:

```
[VoteBridge] The first vote forwarded by a proxy arrived and was accepted (Steve on minecraftvote.net), so this server and the proxy share the same proxy.secret.
```

To avoid paying a vote twice:

- Set `votifier.mode: "OFF"` on the backends so only the proxy takes votes in.
  Quote `"OFF"`; unquoted, YAML reads it as a boolean.
- Let one installation run the rewards: `execute: PROXY` on the proxy, or
  `execute: SERVER` with rewards on the backends.
- Put `site.key` in exactly one config, the proxy's. The same key on the proxy
  and a backend makes both poll, and every MinecraftVote.net vote is rewarded
  twice. Neither side can detect this.
- Do not install both jars on the same server.

### Choosing `execute`

| Value | Use for |
|---|---|
| `SERVER` (default) | `give`, `eco give`, kits, crates, ranks: anything that lives on a backend |
| `PROXY` | A proxy-side economy or permissions plugin, network-wide broadcasts. No server jar needed on the backends. |

### How forwarding works

With `execute: SERVER` the proxy sends the backend only the player name, the
site and the time, signed with `proxy.secret`. The backend looks up the reward
in its own `config.yml`, so your `rewards`, `milestones` and `vote-party`
sections belong on the backends. The proxy's copies are used with
`execute: PROXY`, or when the proxy has no usable secret and runs rewards
itself. Details on the secret are in [CONFIG.md](CONFIG.md#proxy).

The backend confirms every vote it accepts. If the proxy gets no confirmation
within 15 seconds, the vote goes back into the proxy's queue and is sent again
on the player's next join:

```
[VoteBridge] Vote for Steve from minecraftvote.net: the backend did not confirm it, so it waits on the proxy for the next join.
```

A backend without the jar or with the wrong secret therefore delays votes
instead of losing them. Only a confirmation arriving more than five minutes late
can lead to a second reward. Install the jar and the secret on every backend
players can be on, including the lobby.

Vote counts are kept per backend in its own `votes.yml`, so
`%votebridge_votes%` can differ between servers. For one shared count, use
`execute: PROXY`.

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

NuVotifier can stay installed. With `votifier.mode: AUTO` the plugin takes votes
from NuVotifier's event instead of binding the port (Spigot, Paper and
BungeeCord; not on Velocity). To use the built-in listener instead, remove
NuVotifier, or set `votifier.mode: SELF` and move NuVotifier to another port.
`/vb votifier` shows which one is active.

After switching: `/vb test YourName`, the vote site's test button, then one
real vote. Watch the console for a second plugin reacting to the same vote.

## Glossary

| Term | Meaning |
|---|---|
| Votifier | The protocol vote sites use to notify your server. The site connects to your server on a port you choose. |
| Service name | The name a vote site puts into each vote, for example `minecraftvote.net`. Used as the key under `rewards.sites`; not necessarily the site's web address. |
| Proxy, backend | The proxy (Velocity, BungeeCord) is what players connect to; backends are the Bukkit, Spigot, Paper or Folia servers behind it. |
| `proxy.secret` | Shared secret that signs votes forwarded from the proxy to a backend. Identical on the proxy and every backend. |
| Milestone | Extra reward at a vote count, per calendar month (`MONTHLY`) or over all time (`TOTAL`). |
| Vote party | One counter across all players and sites. Runs its commands once when `votes-needed` is reached, then restarts. |
| Offline queue | Rewards for players who were offline, handed out on join or with `/vote claim`. |
