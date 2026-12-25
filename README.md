# SiegeKills – Kriege ohne Banner

Ein kleines Plugin als Ersatz für SiegeWar. Es benutzt Towny, also muss Towny auf
dem Server installiert sein. SiegeWar selbst darf nicht parallel laufen, weil es
den Befehl `/sw` ebenfalls benutzt.

## Was es macht

- Nationen führen Kriege. Punkte gibt es nur für Kills: Angreifer 250 pro Kill,
  Verteidiger 300 pro Kill.
- Ein Krieg dauert 24 Stunden (1 Tag in Echtzeit).
- Erreichen die Angreifer 40.000 Punkte oder die Verteidiger 25.000 Punkte, ist
  der Krieg sofort zu Ende.
- Sonst entscheidet nach 24 Stunden die Punktzahl: Wer mehr Punkte hat, gewinnt
  und erobert die andere Nation. Die Verlierer-Nation löst sich auf und alle ihre
  Towns gehören dem Sieger.
- Solange eine Nation im Krieg ist, kann sie niemand verlassen.

## Befehle

| Befehl | Rechte | Wirkung |
| --- | --- | --- |
| `/siege start <verteidiger> <angreifer>` | Admin | startet einen Krieg |
| `/siege stop <nation>` | Admin | bricht einen Krieg ab |
| `/siege status` | alle | Punkte und Restzeit aller Kriege |
| `/sw resources` | alle | alle Ressourcen-Chests und Zeit bis zum Auftanken |
| `/restockchest <art>` | Admin | gibt dir eine Chest zum Platzieren |

Arten für `/restockchest`: `heal`, `speed`, `strength`, `tntminecart`, `xp`,
`rails`, `cobblestone`.

## So bekommst du die fertige Datei

Java 21 und Maven müssen installiert sein.

1. Ordner entpacken.
2. Windows: `build.bat` doppelklicken. Linux/Mac: im Ordner `bash build.sh` ausführen.
3. Die fertige Datei liegt danach in `target/SiegeKills.jar`.
4. Diese Datei in den `plugins`-Ordner deines Servers kopieren und Server neu starten.

## Einstellungen

Alles Wichtige steht in `plugins/SiegeKills/config.yml`:

- `war.attacker-points-per-kill` und `war.defender-points-per-kill`
- `war.attacker-points-to-win` und `war.defender-points-to-win`
- `war.duration-hours`
- `war.defender-conquers`: erobert auch der Verteidiger bei einem Sieg
- `chests.restock-minutes`, `chests.amounts.*`
- `tnt-minecart.min-y`: Höhe, ab der TNT-Minecarts platziert werden dürfen

## Hinweise

- Punkte gibt es nur, wenn Minecraft den Killer erkennt.
- TNT-Minecarts dürfen nur über der eingestellten Höhe platziert werden, rollen
  danach aber bis Y 0 weiter und explodieren dort normal.
- Die Chests werden vom Server aufgefüllt, dafür muss niemand online sein.
