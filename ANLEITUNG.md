# Obsidian Client – Zwischenstand 0.5.2

Fabric-Mod für Minecraft **1.21.11** (Mojang-Mappings).
Module: Activity Inspector, ESP, Chunk Finder, Freecam, Block ESP.
GUI öffnen mit **Rechte Shift**, Freecam mit **F6** (beides in Optionen → Steuerung änderbar).

## Am einfachsten: GitHub baut die .jar für dich

1. Auf github.com einloggen → oben rechts **+** → **New repository** → Name z. B. `obsidian-client`,
   **Private** auswählen → **Create repository**.
2. Auf der leeren Repo-Seite **„uploading an existing file“** anklicken.
3. Den **Inhalt** des Ordners `obsidian-client` (nicht den Ordner selbst) ins Fenster ziehen –
   also `src`, `.github`, `build.gradle`, `settings.gradle`, `gradle.properties`, `ANLEITUNG.md`.
   Wichtig: Der versteckte Ordner `.github` muss mit. Unter Windows im Explorer
   „Ansicht → Ausgeblendete Elemente“ anhaken, falls du ihn nicht siehst.
4. **Commit changes** klicken.
5. Oben auf den Reiter **Actions** → der Build läuft automatisch (ca. 3–5 Minuten).
6. Grüner Haken → den Lauf anklicken → unten bei **Artifacts** auf **obsidian-client** klicken.
   Du bekommst eine ZIP mit der fertigen `.jar`.
7. Roter Haken → den Lauf öffnen, den Schritt **„Mod bauen“** aufklappen und mir die
   Fehlermeldung schicken (Screenshot reicht).

## Alternativ: selbst bauen (einmalig ca. 10 Minuten)

Du brauchst **Java 21** (z. B. Temurin 21 von adoptium.net).

**Weg A – am einfachsten (empfohlen):**
1. Geh auf https://fabricmc.net/develop/template
2. Mod Name: `Obsidian Client`, Mod ID: `obsidianclient`, Package: `dev.obsidian.client`,
   Minecraft-Version **1.21.11**, Mappings **Mojang**. Keine Split-Sources, kein Kotlin, kein Data-Generation.
3. ZIP herunterladen und entpacken.
4. Im entpackten Projekt den Ordner `src` **löschen** und den `src`-Ordner aus diesem Paket hineinkopieren.
5. In dem Ordner ein Terminal öffnen und `gradlew build` ausführen (Windows: `.\gradlew.bat build`).
6. Die fertige Datei liegt in `build/libs/obsidian-client-0.5.2.jar`
   (nimm die ohne `-sources`).

**Weg B – direkt dieses Paket:** Öffne den Ordner in IntelliJ IDEA (kostenlose Community-Version)
als Gradle-Projekt und starte den Gradle-Task `build`. Falls die Versionen in
`gradle.properties` nicht mehr passen, trag die von https://fabricmc.net/develop ein.

## Installieren

1. Fabric Loader für 1.21.11 installieren (https://fabricmc.net/use/installer).
2. In den `mods`-Ordner: **Fabric API** für 1.21.11 + `obsidian-client-0.5.2.jar`.
3. Starten, auf den Server, **Rechte Shift** drücken.

## Update auf GitHub einspielen

Im Repo auf **Add file → Upload files**, den Ordner `src` und die Datei `gradle.properties`
hineinziehen und **Commit changes** klicken. Gleichnamige Dateien werden überschrieben,
der Build startet automatisch.

## Neu in 0.3.0

- **ESP wie bei Meteor:** Modus Box (3D), 2D oder Leuchten (Umriss), Form Linien/Flächen/beides,
  Füllung in %, Linienstärke, Farben je Entity-Art (Spieler orange, Monster, Tiere, Wassertiere,
  Fledermäuse, Items, Sonstiges), Verblassen in der Nähe, anvisiertes Ziel hervorheben,
  Tracers zu Körper/Kopf/Füßen.
- **Freecam (F6):** Kamera fliegt frei, dein Spieler bleibt stehen und ist sichtbar.
  WASD, Springen = hoch, Schleichen = runter, Sprinten = 3× schneller.
  Geht automatisch aus bei Schaden, Tod oder Weltwechsel (einstellbar).
- **Block ESP:** Diamanten, Antiker Schutt, Smaragd, Gold, Eisen, Spawner, Kisten & Fässer,
  Shulker, Ender-Kiste, Betten, Nether-Portal – jeweils eigene Farbe, Linien/Flächen,
  Tracers, Reichweite, Maximalanzahl. Nahe Chunks werden alle 2 s aktualisiert.
- **Chunk Finder:** zeigt die genauen Fundstellen (kleine türkise Boxen), erkannte Gänge
  (wie TunnelESP), Tracer zu Funden, Flächen-Markierung, Aufschlüsselung je Chunk
  („Deepslate, Redstone“) in Label, Meldung und Fundliste, einstellbare Tiefe für die Gang-Suche.
- **Einstellungen werden gespeichert** (config/obsidianclient.properties).
- Alles ist jetzt in echten Bildschirm-Pixeln gezeichnet → dünnere, saubere Linien.

## Bekannte Grenzen

- Bei FOV-Effekten (Sprinten, Tränke) sitzen Linien leicht daneben.
  Tipp: Optionen → Barrierefreiheit → „FOV-Effekte“ auf 0 %.
- In Freecam kannst du mit Linksklick/Rechtsklick weiterhin Dinge ansprechen – der Server
  lehnt Aktionen außer Reichweite aber ab.
- Falls der Build einen Fehler zeigt: Screenshot vom roten Schritt schicken.
