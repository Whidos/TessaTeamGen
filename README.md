run -> http://localhost:8080/

## Gemeinsame Datenbank

Profile, Elo und Statistiken liegen in `data/teamgen.mv.db`, die mit im Repository ist.

- **Vor dem Spielen:** `git pull`, damit du den aktuellen Stand hast.
- **Nach dem Spielen:** App beenden (sonst ist die Datei evtl. nicht vollständig geschrieben), dann
  `git add data/teamgen.mv.db`, committen und pushen.

## Öffentliches Leaderboard (GitHub Pages)

Nach jedem Push von `data/teamgen.mv.db` auf `master` baut die Action `.github/workflows/pages.yml` eine Nur-Lese-Version
des Leaderboards (inkl. Spielerkarten) und veröffentlicht sie unter https://whidos.github.io/TessaTeamGen/.
Dafür wird die App in der CI mit der Datenbank aus dem Repo gestartet und ihre Daten werden als JSON exportiert.
Die Datenbank im Repo bleibt dabei unverändert.

Einmalig einrichten: im Repo unter *Settings → Pages → Source* „GitHub Actions“ auswählen.
Manuell neu bauen: *Actions → Leaderboard auf GitHub Pages → Run workflow*.
