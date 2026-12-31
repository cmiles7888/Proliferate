# Proliferate on an Ubuntu server

The same app without a window: set up tables, build decks and play from any browser, phone or computer.

```sh
./server.sh            # start (the first start downloads Java 17 and builds the rules engine: 5 to 20 minutes)
./server.sh passcode   # the setup passcode (1234 until you change it: ./server.sh passcode <new one>, then restart)
./server.sh install    # run it as a systemd user service that starts again by itself
```

Needs `git`, `curl` and about 4 GB of free memory; no sudo, no display. Open `http://<server>:7790/`.

**Change the passcode before anybody you don't know can reach the server.** 1234 is the first thing anyone would try.

## Who may do what

| | Needs |
|---|---|
| Set up tables, decks, settings, play against the AI | the setup passcode or a passkey, once per browser (30 days) |
| Join a table | only its link, `http://<server>:7790/r/<CODE>` |

There is **one shared profile and one game at a time**: whoever signs in sees the same decks, settings and table. The
person who starts the game has the host's seat; a second signed-in browser can manage the table but not take that seat.

## Passkeys

Sign in with a fingerprint, face or screen lock instead of the passcode: Settings > Data & support > Passkeys > Add a passkey, once per device.
Browsers allow this only at an https address with a name (or `localhost`), so not at `http://<ip>:7790/`. A passkey works at the
name it was made at. Removing a passkey signs out the browsers that used it.

**Passkeys only.** With a passkey there, the same place offers "Setup passcode: Turn off". It asks for the passkey once, to show that
it works, and signs out every browser that used the passcode; friends still join by their link. The last passkey of an address can't be removed
while the passcode is off. Add one on a second device before you do this. If all are lost, run on the server:

```sh
./server.sh passcode on    # the passcode works again at once, without a restart
```

## Settings (environment)

| Name | Default | |
|---|---|---|
| `PORT`, `HOST` | `7790`, `0.0.0.0` | the one address on the network |
| `PROLIFERATE_DATA_DIR` | `~/.proliferate` | decks, results, settings, passcode, passkeys (public halves only) |
| `PROLIFERATE_PASSCODE` | `web-passcode.txt`, at first `1234` | 4+ characters, or `none` (anybody who opens the page may change everything) |
| `PROLIFERATE_TRUST_PROXY` | `false` | `true` only when nothing but your reverse proxy can reach the port |

Ten wrong passcodes or passkeys, or ten wrong room codes, and that address waits ten minutes. Behind a reverse proxy set
`PROLIFERATE_TRUST_PROXY=true`, or all visitors count as one address.

A new passcode signs everybody out; passkeys stay until they are removed. The outside relay is off; an address can be set under Play with friends > Online rooms.

## Behind a reverse proxy

One port carries pages and sockets. Keep the `Host` header, or sign-in is refused. nginx:

```nginx
location / {
    proxy_pass http://127.0.0.1:7790;
    proxy_http_version 1.1;
    proxy_set_header Host $http_host;
    proxy_set_header Upgrade $http_upgrade;
    proxy_set_header Connection "upgrade";
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_read_timeout 1h;
}
```

Use https for anything outside your home: over plain http the passcode can be read on the way.

## Files

In the data folder (`~/.proliferate`):

| | |
|---|---|
| `my-decks/`, `results/`, `prefs.json` | decks, results, settings |
| `web-passcode.txt` | the setup passcode |
| `web-passcode-off` | there while the passcode is turned off |
| `web-passkeys.json` | the passkeys' names and public keys |
| `web-secret` | the key sign-in cookies are made with; delete it and restart to sign everybody out |

The `web-` files can be read by their owner only. A backup of the folder is a backup of everything.

## Updating

```sh
git pull
./server.sh setup                    # builds the engine again if its patches changed, else done in a moment
systemctl --user restart proliferate
```

The restart compiles the bridge and ends a game that is being played. Log: `journalctl --user -u proliferate -f`.

## How it works

`bridge/src/mtgar/bridge/WebFront.java` is the only thing that listens on the network. The app's own ports (7778 pages,
7779 game, 7780 friends) stay on 127.0.0.1. Test: `java bridge/Launcher.java test webFront`.
