# Troubleshooting

Sorted by symptom, most common cause first. Terms are explained in the
[glossary](SETUP.md#glossary).

Three commands cover most cases:

- `/vb votifier` shows the intake mode, the bound address and port, the
  public key path and whether the token is set.
- `/vb test <player> [site]` runs the reward path as if a vote had arrived.
  If it pays out, your config is fine and the problem is the network. Test votes
  count like real ones.
- `/vb reload` re-reads the config, re-runs the MinecraftVote.net lookup and
  retries the Votifier bind. Nothing needs a restart.

Every accepted vote is logged. `debug: true` adds one line per rejected
connection with the reason. Config errors go to the console, not to chat.
Logs contain player names and remote addresses, so read them before sharing.

## No votes arrive at all

Nothing in the log, no reward from any site.

1. Run `/vb test YourName`. If that gives nothing either, see
   [Rewards do not fire even for /vb test](#rewards-do-not-fire-even-for-vb-test).
2. Run `/vb votifier`. `OFF` means no intake. `NUVOTIFIER` without
   NuVotifier installed means nothing is listening. You want `AUTO` or `SELF`.
3. Compare the port shown there with the port in your listing's settings. A
   mismatch is the most common cause.
4. Check the port is reachable from outside: firewall and host panel. Use the
   vote site's test button or an external port checker.
5. On a network, check the sites point at the proxy, not at a backend with
   `votifier.mode: "OFF"`.

## The vote site says the connection failed

- **Timeout:** the port is not open or not forwarded. Firewall or host problem.
- **Connection refused:** nothing listens on that port. Either the plugin could
  not bind it (see [Port already in use at start](#port-already-in-use-at-start))
  or the site has the wrong port.
- **Connected, but rejected:** the credentials are wrong. A Votifier 2 site with
  the wrong token gets this reply, which some sites show you:

  ```json
  {"status":"error","cause":"VoteRequestException","error":"signature is not valid","errorMessage":"signature is not valid"}
  ```

  The token at the site does not match `votifier.token`. Paste it again, without
  spaces. For Votifier 1, set `debug: true`, read the rejection line in your log
  and paste the complete contents of `rsa/public.key` again; a truncated key is
  common.
- **Wrong host:** the host must be the public address of the machine running the
  listener, not `127.0.0.1` or an internal address like `10.0.0.5`.

## Votes show on the site but nothing happens in game

The site counted the vote, your server logged nothing. Work through
[No votes arrive at all](#no-votes-arrive-at-all), especially the external port
check.

If your server was down when the vote was cast, Votifier could not deliver it.
For MinecraftVote.net listings, `site.key` recovers such votes within about 24
hours (see [SETUP.md](SETUP.md#votes-cast-while-your-server-was-down)). Other
sites have no way to resend.

## Rewards do not fire even for /vb test

1. Is `rewards.default.commands` empty? Then no command runs.
2. Run `/vb reload` and read the console. Usual causes of a broken file: a
   tab instead of spaces, an unquoted value starting with `&`, an unquoted site
   key with dots.
3. Type the command into the console yourself with a real name. If it fails
   there, fix the syntax for that plugin.
4. Commands run as console. A player-only command does nothing; use the form
   that takes a name, for example `kit vote {player}`.
5. Is the plugin that provides the command (economy, crates) loaded?

## The console logs the vote but there is no reward

- The player was offline. The reward is queued for their next join or
  `/vote claim`.
- The command failed. Check the console right after the vote's log line.
- On a network with `execute: SERVER`, see
  [Rewards work on the proxy but not on the backend](#rewards-work-on-the-proxy-but-not-on-the-backend).
- The site has an entry under `rewards.sites`. A site entry replaces `default`
  entirely, so an entry with only a `message` gives no items. Compare the
  service name in the log line with your `rewards.sites` keys.

## Rewards fire twice

- Two installations take the vote in. Typically the proxy and a backend both
  have a reachable listener. Set `votifier.mode: "OFF"` on the backends.
- Another vote reward plugin is still installed. Remove it or disable its
  rewards. NuVotifier alone is fine; it has no rewards.
- Both jars are installed on the same server. Use one per server.
- `site.key` is set in more than one config. Each installation polls and pays
  every MinecraftVote.net vote. Nothing warns about this. Keep the key in one
  config (the proxy's on a network) and reload.

With a single poller, polling does not cause double rewards: a vote that came in
over Votifier is recorded and not paid again.

## Offline players get nothing

1. `offline.queue: false` stores nothing. The vote still counts, the reward is
   dropped.
2. The queue is full (`offline.max-per-player`, default 50). Further votes count
   but their rewards are dropped, and the log says `Queue of <player> is full`.

3. The name entered on the vote site differs from the in-game name.
4. The name is not a valid Minecraft name. Only letters, digits and `_`, up to
   16 characters, optionally after a Floodgate prefix `.` or `*`, are accepted.
   Anything else is ignored and logged at most once a minute:

   ```
   [VoteBridge] Ignored a vote from minecraftvote.net for "@a": not a Minecraft name. Further ones are not logged for a minute.
   ```

   Other Floodgate prefixes are not supported.
5. Have the player run `/vote claim`, or look under their `queue` in
   `plugins/VoteBridge/votes.yml`.

Queued votes only count when they are handed out, so the player's total and
milestone progress move on login, not before. Dropped votes count immediately,
but their reward and any milestone reward they unlock are lost.

## Port already in use at start

The plugin logs a warning naming the port and the likely cause. Everything else
keeps working (site API recovery, rewards, `/vote`, the offline queue); only
Votifier intake is down.

- NuVotifier holds the port. With `votifier.mode: AUTO` the plugin would use
  NuVotifier's event instead of binding (not on Velocity), so you are probably
  on `SELF`. Remove NuVotifier or, except on Velocity, set `votifier.mode` to `NUVOTIFIER`.
- Another plugin or server on the same machine uses the port. Set a free
  `votifier.port` and update it at the vote sites.
- On Linux, ports below 1024 need root.
- `votifier.host` is not an address of this machine. Use `0.0.0.0`.

Fix it and run `/vb reload`; the bind is retried. `/vb votifier` shows
`no` and the reason on the `Listening` line while nothing is bound.

## Rewards work on the proxy but not on the backend

With `execute: SERVER`, the proxy receives the vote but the backend does
nothing, or commands fail on the proxy console.

1. The server jar must be installed on the backend.
2. The secrets must match. Run `/vb proxysecret` on the proxy console, paste
   the value into `proxy.secret` on every backend. A mismatch is logged on the
   backend, at most once every ten minutes:

   ```
   [VoteBridge] A vote message arrived that is well formed but signed with a different proxy.secret than the one in plugins\VoteBridge\config.yml, so it was ignored.
   ```

3. Run `/vb reload` on each backend. The next forwarded vote confirms it:

   ```
   [VoteBridge] The first vote forwarded by a proxy arrived and was accepted (Steve on minecraftvote.net), so this server and the proxy share the same proxy.secret.
   ```

4. If the proxy has no usable secret, it warns and runs the rewards on its own
   console. `give` or `eco give` errors on the proxy console point to this.
5. The rewards must be in the backend's `config.yml`. The proxy never sends
   commands.

6. The proxy and every backend must run the same VoteBridge version. A backend
   that is newer than the proxy refuses its votes and says so:
   `The proxy sent a vote in the format of VoteBridge 1.1 or older ... Update the
   proxy jar`. A backend that is older than the proxy cannot read the votes at
   all, so the proxy logs `A backend did not confirm a forwarded vote ... Either
   that backend runs an older VoteBridge than this proxy (update the server jar
   there ...)`. Either way the vote is kept on the proxy and sent again, so
   nothing is lost while you update.

If the proxy logs `the backend did not confirm it`, the vote was put back in
its queue and is resent on the player's next join, with the same numbers, so
it is not counted twice. Every backend players can be on, including the lobby,
needs the jar, the secret and the same version.

Vote counts are kept by the proxy and are the same on every backend; see
[Vote counts on a network](CONFIG.md#vote-counts-on-a-network).

## /vote shows chat links instead of the menu on a network

With `execute: SERVER` the proxy leaves `/vote` to the backends, so the backend
the player is on opens its menu. The proxy only answers `/vote` itself while it
runs the rewards on its own console: with `execute: PROXY`, or when it has no
usable `proxy.secret` (its startup log then says so). If players still get
chat links, check that the backend has the server jar of 1.2.0 or newer and
that `enabled` in its `menu.yml` is `true`.

## A milestone did not fire

1. Is `milestones.enabled` true?
2. With `period: MONTHLY` only the current calendar month (UTC) counts.
3. Steps must be plain numbers (`5:`), not quoted.
4. Votes whose reward was dropped (queue full or off) advance the count but do
   not pay the milestone reward.
5. Use `{count}` for the step number. `{needed}` only exists in
   `vote-party.broadcast` and shows `0` in a milestone message.
6. Check the console for a failing command right after the vote.
7. A step with only a `broadcast`, or with `message: ""`, gives the player
   nothing visible.

## config.yml was refused

```
[VoteBridge] config.yml: execute: "PROXI" is not one of PROXY, SERVER.
```

A value is misspelt. On a reload the previous config stays active. At start, no
votes are taken in until the file is fixed and reloaded, so that a broken file
never leads to a new Votifier token. `config.yml is not valid YAML` means the
file itself is broken, usually a tab or a missing quote; the following lines
name the position.

## votes.yml was moved aside

```
[VoteBridge] votes.yml could not be read (...). It was moved to votes.yml.broken-1765281600 and counting starts fresh.
```

The file was damaged, usually by a crash during a write or a manual edit. Counts
and the offline queue start from zero. To restore them, fix the YAML in the
`.broken-` file, stop the server, rename it back to `votes.yml` and start again.

## Votes from one site are refused in bursts

The listener allows four open connections per address (IPv6: per /64) and gives
each five seconds to deliver its vote. Real vote sites stay within that. If all
connections appear to come from one address, for example behind a reverse
proxy, a tunnel or Docker's userland proxy, all sites share those four slots.
Expose the Votifier port directly or use host networking.

## Frequently asked questions

### Do I need NuVotifier?

No. The plugin handles Votifier v1 and v2 itself. An existing NuVotifier can
stay on Spigot, Paper and BungeeCord: with `votifier.mode: AUTO` the plugin
takes votes from NuVotifier's event. On Velocity, remove NuVotifier.

### Does it work on Velocity?

Yes, with the proxy jar, which runs on both Velocity and BungeeCord. The data
folder on Velocity is `plugins/votebridge/`.

### Does it work on Folia?

Yes, with the same server jar. Rewards run on the global region and the
player's own region, so there is nothing to configure.

### Can I use it without MinecraftVote.net?

Yes. Leave `site.key` empty and add your links to `vote-links`. The plugin then
makes no outgoing requests. You lose only the recovery of missed votes and the
automatic vote link.

### Where is my token?

`votifier.token` in `plugins/VoteBridge/config.yml`. It is never logged. A
site asking for a public key wants the contents of `rsa/public.key` instead.

### Is any data sent anywhere?

Only with a `site.key`. The plugin then contacts `site.url` to look up your
listing, to fetch unrewarded votes every `poll-seconds` and to mark them as
claimed. Without a key it sends nothing.

## Reporting a bug

Open an issue at
[github.com/DevKayo/VoteBridge/issues](https://github.com/DevKayo/VoteBridge/issues)
with the plugin version, your server and proxy software with versions, the
output of `/vb votifier` and the console lines around the vote with
`debug: true`. Never include `votifier.token`, `site.key`, `proxy.secret` or
`rsa/private.key`.
