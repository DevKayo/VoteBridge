## VoteBridge 1.3.0

**Easier setup**
- `/vb` opens an admin window in the game: setup check with the next step, the reward
  (add or remove commands with a click or type your own), the vote link, the
  MinecraftVote.net key, the details for your vote sites with a button that copies the
  token, a test vote and switches for announcements and reminders. Changes are written
  into `config.yml` in place, so your comments stay, and applied right away.
- The window speaks German to German game clients and English to everyone else.
- On a proxy, `/vb` lists the commands and `/vb status` shows how votes arrive and what is
  still missing.

**New look**
- The `/vote` menu is now three clean rows without a frame: stats on the left, the vote
  sites in the middle. The top voters are an optional item. A frame and a close button
  are in `menu.yml` as examples.
- Every chat message uses one colour scheme and the `VOTE ▷` prefix. The vote
  announcement and the reminder are short and plain: `Steve voted and received a gift! (/vote)`.
- New installs get the new defaults. Existing installs keep their files, delete
  `menu.yml` (and `config.yml` if you want the new texts) to get them.

**Fixes**
- The vote reminder is also sent when no vote link is set and the message has no link.

Update the proxy and every backend to the same version.

---

### Which file do I download?

You only need **one** of the two jars below. Ignore "Source code (zip)" and "Source code (tar.gz)", GitHub adds those automatically and they are only for developers.

| File | Use it if you run | Where it goes |
|---|---|---|
| `votebridge-server-<version>.jar` | one normal server: Spigot, Paper, Purpur, Folia or Bukkit | `plugins/` of the server |
| `votebridge-proxy-<version>.jar` | a network with a proxy: Velocity or BungeeCord | `plugins/` of the proxy |

On a network you need the proxy jar on the proxy and the server jar on every backend server, all in the same version. Never put both jars on the same server. Setup guide: https://github.com/DevKayo/VoteBridge#installation
