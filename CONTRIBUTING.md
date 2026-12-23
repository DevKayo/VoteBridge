# Contributing

Bug reports, ideas and pull requests are welcome. For a larger change, please
open an issue first, so we can agree on the approach before you write the code.

## Building

You need JDK 21 or newer and Maven.

```bash
git clone https://github.com/DevKayo/VoteBridge.git
cd VoteBridge
mvn clean package
```

This also runs the tests. The jars are in `server/target/` and `proxy/target/`.

## Modules

| Module | Content |
|---|---|
| `common` | Code shared by both jars |
| `server` | Bukkit, Spigot, Paper and Folia plugin |
| `proxy` | Velocity and BungeeCord plugin |

## Pull requests

- One topic per pull request.
- The code has to run on Java 17 and on Folia.
- Add a test where the change can be tested without a server.
- Update `docs/` when a setting, command or message changes.
- Say on which server software you tried it.
