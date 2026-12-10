# BetterTPA

A Bukkit/Spigot teleport-request plugin for Minecraft 1.12.2.

## Commands
- /tpa <player> - ask to teleport to a player.
- /tpahere <player> - ask a player to teleport to you.
- /tpaccept and /tpdeny - answer the latest incoming request.
- /tpcancel - cancel your outgoing request.
- /back - return to the location you were at before your last successful teleport.
- /tpignore <player> and /tpunignore <player> - manage ignored request senders.
- /tpatoggle - toggle incoming requests.

## Safety and behaviour
- Teleports have a configurable countdown, cancelled by movement or damage by default.
- /back stores the origin of successful teleports and does not replace it with your death location.
- Safe destination search requires solid ground, two clear blocks, and avoids liquids, fire, cactus, magma, and nearby hostile mobs.
- If a player killed you, the area around that death is excluded from safe /back destinations.
- If no safe destination is found, the teleport is cancelled.
- Player history, ignored players, and request toggles are saved in the plugin data folder.

## Build
GitHub Actions builds target/BetterTPA.jar on pushes to main. Download it from the workflow run's Artifacts section.
