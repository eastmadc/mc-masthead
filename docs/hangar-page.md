![Masthead: the AI newspaper for your server](https://raw.githubusercontent.com/eastmadc/mc-masthead/v1.0.0/branding/header-1200x400.png)

# Masthead

**A daily newspaper for your Minecraft server.**

Every morning Masthead turns what happened on your server into a short newspaper, written from the game's real stats
and events. Players read it on a web page, as a written book in game, or in a short message when they join.

> Read "Known limits" below before you install.

![A sample front page](https://raw.githubusercontent.com/eastmadc/mc-masthead/v1.0.0/branding/screenshot-front-page.png)

### What's in a paper

- **A front-page story** about the day's best moment, built from the server's real stats and events.
- **Obituaries** for the day's deaths, written very seriously.
- **Sports** for PvP, and two **daily awards**: best play and most chaotic play.
- **Police Blotter**: players messing with each other's chests, beds, pets and horses. Names and counts only, never
  where.
- **Building Report**: who placed the most blocks, and what with. Never where or when.
- **Horoscopes**, a **weather report** from server lag, and an optional **animal watch**.
- **Letters to the Editor**: players write in with `/letter`. An AI editor picks the best ones.
- **Player stat cards** on the web page, and `/stats` in game.
- **Construction news** (optional, off by default): stories about what players build, never where it is. Each player
  chooses whether their builds can be written about.

You name the paper, give it a theme ("a small-town paper for a town that takes its chickens far too seriously"),
choose American or British spelling, and pick how hard it jokes. Out of the box it is set for all ages. The web page
also fits a phone.

![The Player Cards page](https://raw.githubusercontent.com/eastmadc/mc-masthead/v1.0.0/branding/screenshot-player-cards.png)

[The front page on a phone](https://raw.githubusercontent.com/eastmadc/mc-masthead/v1.0.0/branding/screenshot-phone.png)

### In game

![Today's paper as a written book](https://raw.githubusercontent.com/eastmadc/mc-masthead/2032fd7ccb02064806874ccb5bb827731f31ed4d/branding/screenshot-ingame-book-front-page.png)

![The join message and /stats in chat](https://raw.githubusercontent.com/eastmadc/mc-masthead/2032fd7ccb02064806874ccb5bb827731f31ed4d/branding/screenshot-ingame-chat-join-and-stats.png)

![An obituary page in the book](https://raw.githubusercontent.com/eastmadc/mc-masthead/2032fd7ccb02064806874ccb5bb827731f31ed4d/branding/screenshot-ingame-book-obituaries.png)

![/news qr gives a map with a QR code to the web paper](https://raw.githubusercontent.com/eastmadc/mc-masthead/2032fd7ccb02064806874ccb5bb827731f31ed4d/branding/screenshot-ingame-qr-map.png)

Screenshots from a test server with made-up players.

### Who writes it

| `writer.mode` | What it means |
|---|---|
| `none` (default) | No AI. A plain "just the facts" paper. Free, no key, no AI called. |
| `anthropic` | Claude through Anthropic's API. You bring your own API key. Needs Paper 1.21.11 or newer. |
| `openai-compatible` (beta) | Any service that speaks the OpenAI chat format (OpenAI, OpenRouter, Gemini, Groq, Mistral), or a model on your own machine (Ollama, LM Studio). |
| `command` | A program on your machine that reads the prompt and prints the paper. |
| `exchange` | A helper program outside the server answers the prompts, so AI logins stay away from the server. |

### About AI

Masthead can use AI to write the paper. Here is exactly how:

- **You choose the AI, or no AI.** Masthead calls only the AI service you set up in `config.yml`. It has no AI
  service of its own, and no account with us.
- **No AI is the default.** With `writer.mode: none`, Masthead prints a plain paper from the facts. No AI is
  called, and nothing about your server goes to an AI service.
- **Nothing is behind a paywall.** Masthead is free. If you use a paid AI service, you pay that service directly.
  Every feature can also run on a free local model (Ollama or LM Studio). We have not tested a local model ourselves
  yet. Letters to the editor need an AI writer, and a local one counts.
- **AI drafts are checked.** Before anything prints, Masthead checks the AI's draft against the day's facts and a
  built-in word filter. A draft that fails is rewritten up to two times. If it still fails, Masthead drops the
  failing part, and if that does not work either, the plain paper prints instead. The check is not perfect: it does
  not check every small number or sentence.
- **What the AI sees.** Player names and their game stats for the day, and letters with the sender's name. Masthead
  leaves out the IP addresses and build positions it records. But letters, tips and your owner column notes are sent as
  written, with any address or position in them. Letters that match a short built-in list of worry phrases, and
  letters or tips that name a hidden player as a whole word, are never sent. Every other letter can be sent, including ones the AI
  editor then flags as worried.
- **Players under 18.** If your players are under 18, check your AI provider's rules for products used by minors: you
  are the operator. Or use a model on your own machine.
- **A spend limit.** `writer.monthly-budget-usd` (default $10) stops paid AI for the rest of the month when it is
  reached. Also set a limit with your AI provider.

### What leaves your server

Masthead has no telemetry, no update check and no bStats.

| Where it goes | When | What |
|---|---|---|
| Maven Central (or Paper's mirror) | First start, every mode | A download of one library (`anthropic-java` 3.25.0) and its parts. Nothing about your server is sent. |
| Your AI provider (or whatever your own program contacts) | Only with an AI writer | The day's facts (player names, stats, deaths, PvP, blotter names and counts, build counts, your owner column notes). Letters with the sender's name, and news tips without it. Letters that match a short built-in list of worry phrases, and letters or tips that name a hidden player as a whole word, are never sent; every other letter can be. |
| Your ntfy topic or Discord webhook | Only if you set alerts | A short summary when the paper is out, the names of yesterday's readers and letter counts. With construction news on: "Building check" lines (who broke about how many blocks of whose build, also for players who chose `/news build private`, never for hidden players) and new or cleared build names with their builders. An alert when a letter sounds worried; the writer's name goes to ntfy only, never to Discord. |

IP addresses that Masthead records never leave the server. The alerts name players, so keep the Discord channel private
and the ntfy topic long and random.

### Install

1. Put `Masthead-<version>.jar` in `plugins/` and start the server. The first start needs internet.
2. In `plugins/Masthead/config.yml`, set at least `paper.name`, `web.public-url` and `writer.mode`.
3. Run `/masthead reload`, then `/masthead now` to print today's paper.

After that the paper comes out every day at `schedule.time` (05:30 by default).

**Check privacy before you share the address.** If you or your players have concerns, it is up to you to set Masthead
up for them: start with `privacy.hide-players`, `privacy.never-mention` and the switches under `features`. They cover
only Masthead: other plugins, such as a live map, have their own settings.

**The web page is open from the first start.** Anyone who can reach port 8150 on the machine can read the paper and
a stat card for every player with 10 minutes or more of play. It has no password. To keep it closed from the start,
create `plugins/Masthead/config.yml` yourself before the first start with only these lines (Masthead fills in the
rest):

```yaml
web:
  bind: "127.0.0.1"    # or  mode: off
```

On a fresh install the console prints three warnings (two `Mailroom is off: ...` lines and one
`web.public-url is empty: ...` line) until you finish the setup. That is normal.

### Requirements

- Paper 1.21.8 or newer, or a Paper fork such as Purpur. The Anthropic writer needs Paper 1.21.11 or newer.
- Not Spigot, not CraftBukkit, not Folia.
- The Java version your Paper needs: Java 21 for Paper 1.21.x, Java 25 for Paper 26.1 and newer.
- The server must be allowed one download from Maven Central on first start (every mode, even with no AI). If your
  host blocks outbound downloads, Masthead will not load.
- A free port for the web page (8150 by default), or another web server to put the pages in, or no web page.

Tested on a running server: Paper 1.21.8 and Paper 1.21.11 on Java 21, Paper 26.3, Purpur 26.3, Paper 26.4 and Paper 26.4.1 on Java 25. Some of these runs used an earlier Masthead version.

### Commands

| Command | Who | What |
|---|---|---|
| `/news` | everyone | Today's paper: link, `/news qr` (QR map), `/news paper` (book), `/news write` |
| `/letter` | everyone | Write a letter or send a news tip (a form opens) |
| `/awards`, `/stats [player]` | everyone | Today's awards; season stats |
| `/news build ...` | everyone | Construction news: choose public or private, name a build, mark one secret |
| `/masthead status`, `reload`, `now`, `preview`, `selftest` | ops | Status, reload the config, print now, private preview, console check |
| `/masthead construction ...` | ops | Construction news: status, pause, fixes |

Permissions: `masthead.use` (everyone), `masthead.write` (everyone; letters), `masthead.admin` (ops).

### Known limits

- A young project. Please report what breaks.
- Paper and its forks only. It does not run on Spigot, CraftBukkit or Folia.
- No internet on the first start means Masthead does not load.
- The OpenAI-compatible writer is beta: tested once, with one paid provider. Local models are not tested by us yet.
- The fact check is not perfect. Read your first few papers.
- The worried-letter alert is a help, not a safety system. The built-in phrase list is short, and the AI editor can
  miss a letter.
- The word filter and the worry phrases know English only.
- When that phrase list catches a letter, the player is shown the US crisis number 988. Set the number for your country
  in `features.crisis-number`.
- Letters need an alert channel (ntfy or a private Discord webhook) and an AI writer. Without both, `/letter` stays
  closed.
- The built-in web server is small: it closes every connection 15 seconds after it opens. On a big public server,
  or one with slow readers, put the pages behind a real web server (`web.mode: folder`).
- Printed papers are not rewritten. Hiding a player or a build counts from the next paper.
- Construction news does not count WorldEdit or FAWE edits.
- The spend limit is a guard, not a bill.

### Links and support

- Source, full README and settings: https://github.com/eastmadc/mc-masthead
- Bug reports: https://github.com/eastmadc/mc-masthead/issues (paste `/masthead status share`, never `config.yml`:
  it holds your API key)
- Security problems: report privately on GitHub (the repository's Security tab), not in a public issue.
- Masthead is a hobby project. Support is best effort.

MIT License. Bundled parts (a QR code library and three fonts) keep their own licenses.