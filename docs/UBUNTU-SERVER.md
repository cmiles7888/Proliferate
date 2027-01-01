# Proliferate on an Ubuntu server

The same app without a window: set up tables, build decks and play from any browser, phone or computer.

```sh
./server.sh            # start (the first start downloads Java 17 and builds the rules engine: 5 to 20 minutes)
./server.sh pin        # the setup PIN (1234 until you change it: ./server.sh pin <new one>, then restart)
./server.sh install    # run it as a systemd user service that starts again by itself
```

Needs `git`, `curl` and about 4 GB of free memory; no sudo, no display. Open `http://<server>:7790/`.

**Change the PIN before anybody you don't know can reach the server.** 1234 is the first thing anyone would try.

## Who may do what

| | Needs |
|---|---|
| Set up tables, decks, settings, play against the AI | the setup PIN or a passkey, once per browser (30 days) |
| Join a table | only its link, from the relay or `http://<server>:7790/r/<CODE>` |

There is **one shared profile and one game at a time**: whoever signs in sees the same decks, settings and table. The
person who starts the game has the host's seat; a second signed-in browser can manage the table but not take that seat.

## Passkeys

Sign in with a fingerprint, face or screen lock instead of the PIN: Settings > Data & support > Passkeys > Add a passkey, once per device.
Browsers allow this only at an https address with a name (or `localhost`), so not at `http://<ip>:7790/`. A passkey works at the
name it was made at. Removing a passkey signs out the browsers that used it.

**Passkeys only.** With a passkey there, the same place offers "Setup PIN: Turn off". It asks for the passkey once, to show that
it works, and signs out every browser that used the PIN; friends still join by their link. The last passkey of an address can't be removed
while the PIN is off. Add one on a second device before you do this. If all are lost, run on the server:

```sh
./server.sh pin on    # the PIN works again at once, without a restart
```

## Settings (environment)

| Name | Default | |
|---|---|---|
| `PORT`, `HOST` | `7790`, `0.0.0.0` | the one address on the network |
| `PROLIFERATE_DATA_DIR` | `~/.proliferate` | decks, results, settings, PIN, passkeys (public halves only) |
| `PROLIFERATE_PIN` | `web-pin.txt`, at first `1234` | 4+ characters, or `none` (anybody who opens the page may change everything) |
| `PROLIFERATE_RELAY` | `on` | links for friends anywhere, through Proliferate's relay; `off` = only the link straight to this server; or the `wss://` address of another relay |
| `PROLIFERATE_TRUST_PROXY` | `false` | `true` only when nothing but your reverse proxy can reach the port |

Ten wrong PINs or passkeys, or ten wrong room codes, and that address waits ten minutes. Behind a reverse proxy set
`PROLIFERATE_TRUST_PROXY=true`, or all visitors count as one address.

A new PIN signs everybody out; passkeys stay until they are removed.

## Friends outside your network

As in the app, a table gets a link at Proliferate's relay that works from anywhere; that one is copied and shared first. The server's own link
(`/r/<CODE>`) is beside it, for whoever can reach its address. The server connects out to the relay, so no port has to be
opened. Names and game messages pass through it, encrypted on the way but readable for whoever runs the relay; deck files don't
([PRIVACY.md](../PRIVACY.md)). The relay only brings friends to a table; nobody can sign in to the server through it. If it can't be reached, the server's own link still works.

`PROLIFERATE_RELAY=off ./server.sh` (or `... ./server.sh install`) keeps the server to itself: no relay, no open tables, no friends list.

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

Use https for anything outside your home: over plain http the PIN can be read on the way.

## Files

In the data folder (`~/.proliferate`):

| | |
|---|---|
| `my-decks/`, `results/`, `prefs.json` | decks, results, settings |
| `web-pin.txt` | the setup PIN |
| `web-pin-off` | there while the PIN is turned off |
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
