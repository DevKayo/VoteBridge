## VoteBridge 1.3.1

**Fixes**
- On a network a backend no longer pays a vote twice when its confirmation does not
  reach the proxy (the player switched servers or left, or the backend lagged more than
  15 seconds). Every forwarded vote keeps one id across resends and proxy restarts, and
  the backend remembers the ids it handled in `votes.yml`. When the voter already left,
  the backend confirms over another player on it.
- A backend that fails to hand out a forwarded vote no longer confirms it, so the proxy
  sends it again.
- `/vb reload` on the proxy keeps the votes that wait for a confirmation, so a late
  confirmation still counts.
- A vote site that retries a Votifier delivery with the same cast time no longer pays the
  vote twice. A MinecraftVote.net vote delivered late over Votifier is matched to the
  same vote fetched through the site API by its cast time.
- Votes fetched from the site API right before a shutdown are no longer lost.
- `votes.yml` is written within a second after every vote instead of up to 30 seconds
  later.
- `/vb reload` and changes in the `/vb` window keep the Votifier listener running when
  its settings did not change.
- The site API no longer blocks the poller when an answer stops halfway.
- The Velocity plugin version comes from the build.

**New**
- `votifier.v1: false` turns off votes in the old Votifier 1 format.
