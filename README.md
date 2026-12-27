# Slimefun (HxSlime)

A customised build of [Slimefun United](https://github.com/Slimefun-United/Slimefun-United) for Paper 1.21 (Java 21).

It still loads as `Slimefun`, so addons work as usual. HxSlime is only the name shown in the console.

## Install

1. Back up `plugins/Slimefun/` and `data-storage/`.
2. Stop the server and put the jar in `plugins/`, replacing any other Slimefun jar.
3. Start the server and run `/sf versions`.

## Changes in this build

- Fixes for cargo, machines, Androids and item loss
- Faster cargo networks and item checks
- `/sf androidstatus` for checking Androids
- Startup summary in the console
- Miner Androids can hold 15 spare lava buckets as fuel (in the source, not yet in the released jar)

## Commands

| Command | Use |
|---|---|
| `/sf guide` | Get the guide book |
| `/sf search <item>` | Search the guide |
| `/sf cheat` | Open the item menu for staff |
| `/sf give <player> <item> [amount]` | Give a Slimefun item |
| `/sf timings` | See what is using server time |
| `/sf reload` | Reload settings |

Run `/sf help` for the rest. Permissions are listed in [plugin.yml](src/main/resources/plugin.yml).

## Configuration

Settings are in `plugins/Slimefun/config.yml`. Keep `auto-update` off, or an official build could replace this one.

## Build

Run `./mvnw clean package` with JDK 21. The jar is written to `target/`.

## Credits

This build only exists because of the people who made Slimefun:

- **[Slimefun](https://github.com/Slimefun/Slimefun4)**: the original plugin, created by
  [TheBusyBiscuit](https://github.com/TheBusyBiscuit) and developed with
  [WalshyDev](https://github.com/WalshyDev), [J3fftw1](https://github.com/J3fftw1),
  [LinoxGH](https://github.com/LinoxGH), [svr333](https://github.com/svr333) and many other contributors
- **[Slimefun Gugu Project](https://github.com/SlimefunGuguProject/Slimefun4)**: the popular Chinese fork, by
  [StarWishsama](https://github.com/StarWishsama), [Xzavier0722](https://github.com/Xzavier0722),
  [ybw0014](https://github.com/ybw0014) and contributors
- **[Slimefun United](https://github.com/Slimefun-United/Slimefun-United)**: the fork this build is based on, by
  [womzil](https://github.com/womzil) and contributors

Thank you all! Please report problems with this build here, not to them.

## License

GPL-3.0, see [LICENSE](LICENSE).
