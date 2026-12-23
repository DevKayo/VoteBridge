# Security

## Supported versions

Only the [latest release](https://github.com/DevKayo/VoteBridge/releases/latest)
gets fixes. Please check that the problem still exists there.

## Reporting a problem

Please do not open a public issue. Send a private message to
[DevKayo on BuiltByBit](https://builtbybit.com/creators/devkayo.84544/) with:

- the VoteBridge version and your server or proxy software
- what an attacker can do, and what they need for it
- the steps to reproduce it

Typical examples are forged votes, rewards paid without a vote, or a way to run
commands through a vote.

## If a credential leaked

`votifier.token`, `rsa/private.key`, `site.key` and `proxy.secret` are
credentials. If one of them was posted in public, replace it and update the
place that uses it: the vote site, the backends or the proxy.
