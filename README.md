# HungerGames (Paper / Spigot 1.21.11)

A lightweight Hunger Games plugin with configurable arena bounds, spawn points, parties, a 60-second preparation countdown with on-screen titles during the final 10 seconds, elimination tracking, and a GitHub Actions build workflow.

## Requirements

- Paper or Spigot 1.21.11
- Java 21 on the Minecraft server
- A GitHub account to build the plugin without compiling it on your own computer

Paper is recommended for server performance. The plugin uses only the Bukkit/Paper API and does not need extra runtime plugins.

## Admin setup

1. Put `HungerGames-1.1.0.jar` in the server's `plugins` folder and restart the server.
2. Stand in the arena world and run `/hg wand`.
3. Left-click a block for Pos1 and right-click a block for Pos2. The complete 3D cuboid is saved to `plugins/HungerGames/config.yml`. Select corners that span the arena's full playable height as well as its floor plan; the selected Y coordinates are enforced too.
4. Run `/hg spawnwand`. Right-click the top face of each spawn platform to add a spawn point. Each spawn is centred above the clicked block and faces the direction you are looking. Left-click a spawn platform (or the block at the spawn position) to remove that spawn.
5. Add at least as many valid spawn points as the number of players you plan to start. For 100 players, set up at least 100 points. Spawn positions must be inside the selected 3D arena; make sure the selected vertical range includes the players' feet positions above the spawn platforms.
6. Optionally run `/hg teamsize 2` for duos or `/hg teamsize 4` for squads. Use `1` for solo matches.
7. Players form parties with `/team create`, `/team invite <player>`, and `/team accept <leader>`. `/team list` shows the current party and `/team leave` leaves it.
8. Run `/start` to start immediately. Non-spectator online players are teleported in batches, then frozen for the 60-second countdown (players remain fixed at their spawn points, and the title countdown appears during the final 10 seconds). `/hg stop` force-ends a match.

All arena corners, spawn points, and team-size settings persist in `config.yml`. Party membership and pending invitations are in-memory and reset when the server restarts.

## Commands

### Admin (operator only)

- `/hg wand` — get the arena selection axe.
- `/hg spawnwand` — get the spawn-point tool.
- `/hg clearspawns` — remove every saved spawn point.
- `/hg teamsize <1-100>` — set the maximum party size.
- `/hg stop` — force-end a running match.
- `/hg info` — show arena, spawn, team-size, and match status.
- `/start` — teleport players and start the countdown.

### Players

- `/team create`
- `/team invite <player>`
- `/team accept <leader>`
- `/team leave`
- `/team list`

Friendly fire is intentionally enabled, including between teammates.

## Build on GitHub (no local compilation)

1. Sign in to GitHub and create a **new public repository** (a private repository also works).
2. On the repository page, choose **Add file → Upload files**.
3. Upload the contents of this project folder and commit them to the `main` branch. Be sure the hidden `.github` folder is included. If your file picker hides it, use **Add file → Create new file**, name the file `.github/workflows/build.yml`, and paste in the included `build.yml` file's contents before committing.
4. Open the repository's **Actions** tab. Select **Build HungerGames**, then open the newest successful run.
5. Scroll to **Artifacts** and download **HungerGames-1.1.0**. GitHub downloads it as a ZIP; extract the ZIP to get `HungerGames-1.1.0.jar`.
6. Stop the Minecraft server, remove the old `HungerGames-1.0.0.jar` from the server's `plugins` folder, copy in `HungerGames-1.1.0.jar`, and start the server again. Keep your existing `plugins/HungerGames/config.yml`; the plugin upgrades its default countdown automatically.

GitHub Actions retains the build artifact for 30 days. Every push to `main` or `master` also starts a new build.

## Important behaviour notes

- The arena is a 3D cuboid: a player must remain within the X, Y, and Z bounds selected by the two wand clicks.
- The game requires at least two participating teams and one saved spawn per participating player. It will refuse to start rather than place players on top of one another.
- Teammates are assigned to the nearest available spawn points as a group. Teleports are spread across scheduler ticks to avoid one large burst.
- Players who die drop their inventory and become spectators. Disconnecting during an active match counts as an elimination.
- At match end, participating online players have their original game mode restored. Inventories and locations are not rolled back.


## Version 1.1.0 update

- Players are held at their assigned spawn positions for the entire countdown. They can still look around, but cannot walk, jump, or be pushed away from their spawn.
- The preparation countdown is 60 seconds by default. Large on-screen countdown titles and countdown sounds appear only during the final 10 seconds.
- `/hg stop` ends the Hunger Games match and leaves the Minecraft server running. Do not use Minecraft's `/stop` command unless you intend to shut the server down.
- When upgrading from 1.0.0, the plugin automatically changes the old default 10-second countdown to 60 seconds. Custom countdown values other than 10 are preserved.
